#!/usr/bin/env bb
;; Show how far the test of a model is. It only reads files, so it does not disturb a test.
;; Usage: bb scripts/status.clj [variant] [once]
;; Without a variant, it shows the one that ran last. In a terminal, it refreshes until Ctrl-C.
(ns status
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [cheshire.core :as json]
            [clojure.edn :as edn]
            [clojure.string :as str]))

(def root (fs/parent (fs/parent (fs/absolutize *file*))))
(defn path [& parts] (str (apply fs/path root parts)))
(defn read-edn [file] (when (fs/exists? file) (edn/read-string (slurp file))))

(def config (read-edn (path "config.edn")))
(def coding (read-edn (path "coding/tasks.edn")))
(defn read-variants []
  (into {} (for [f (fs/glob (path "models") "*.edn")
                 v (:variants (read-edn (str f)))]
             [(:id v) v])))
(def variants (read-variants))

(defn now [] (System/currentTimeMillis))
(defn modified [file] (if (fs/exists? file) (.toMillis (fs/last-modified-time file)) 0))
(defn minutes-since [t] (/ (- (now) t) 60000.0))

;; ---- The plan of a test, from the settings

(defn parts
  "Each part has a name, the number of its steps, and its result files."
  [{:keys [id runs image-args coding] :or {runs 1}}]
  (let [count-runs (fn [tasks default] (reduce + (map #(or (:runs %) default) tasks)))]
    (concat [{:part :short :label "short tasks" :total (count-runs (:tasks config) runs)
              :file (path "results" (str id ".edn"))}]
            (when image-args
              [{:part :images :label "images" :total (count-runs (:image-tasks config) runs)
                :file (path "results/images" (str id ".edn"))}])
            (when coding
              (for [run (range 1 (inc (:coding-runs config)))
                    :let [suffix (when (> run 1) (str "-run" run))]]
                {:part :coding :label (str "coding run " run) :total (count (:tasks status/coding)) :suffix suffix
                 :file (path "results/coding" (str id suffix ".edn"))})))))

(defn passed? [{:keys [hidden original] :as r}]
  (if hidden (boolean (and (:passed hidden) (:passed original))) (:passed r)))

(defn step-minutes [r] (or (:minutes r) (/ (or (:total-s r) 0) 60.0)))

(def median-minutes
  "The median minutes of one step in each part, from all variants. It is the estimate for a model without results."
  (delay
    (into {} (for [[part ps] (group-by :part (mapcat parts (vals variants)))
                   :let [ms (sort (map step-minutes (mapcat #(:results (read-edn (:file %))) ps)))]
                   :when (seq ms)]
               [part (nth ms (quot (count ms) 2))]))))

;; ---- The step that runs now

(defn server
  "The test server of a variant: its start time and its arguments. Nil when it does not run."
  [{:keys [id]}]
  (let [port (get-in config [:server :port])
        pid (first (str/split-lines (:out (p/sh "lsof" "-nP" "-t" (str "-iTCP:" port) "-sTCP:LISTEN"))))
        log (path "logs" (str id ".log"))]
    (when (and (seq pid) (fs/exists? log)
               ;; The running variant has the newest log.
               (= (fs/file-name log)
                  (fs/file-name (apply max-key #(modified (str %)) (filter #(variants (fs/strip-ext (fs/file-name %)))
                                                                          (fs/glob (path "logs") "*.log"))))))
      (let [[_ d h m s] (re-find #"(?:(\d+)-)?(?:(\d+):)?(\d+):(\d+)" (:out (p/sh "ps" "-o" "etime=" "-p" pid)))
            n #(if % (parse-long %) 0)]
        {:start (- (now) (* 1000 (+ (* 86400 (n d)) (* 3600 (n h)) (* 60 (n m)) (n s) 1)))
         :command (:out (p/sh "ps" "-ww" "-o" "command=" "-p" pid))
         :log log}))))

(defn log-facts
  "The progress of the current answer, from the log of llama.cpp."
  [log]
  (let [text (slurp log)
        live (last (str/split text #"launch_slot_"))
        [_ tokens speed] (last (re-seq #"n_gen =\s+(\d+), tg =\s+([\d.]+)" live))]
    {:writing (when (and tokens (not (str/includes? live "release:")))
                (format "%s tokens in this answer, %s tokens/s" tokens speed))}))

(defn agent-facts
  "The turns, the use of the context and the start of a coding task, from the events of the agent."
  [events]
  (let [ms (with-open [r (clojure.java.io/reader events)]
             (doall (for [line (line-seq r) :when (str/includes? (subs line 0 (min 40 (count line))) "\"message_end\"")
                          :let [e (try (json/parse-string line true) (catch Exception _ nil))] :when e]
                      (:message e))))
        answers (filter #(= "assistant" (:role %)) ms)]
    {:turns (count answers)
     :start (:timestamp (first ms))
     :context (* 100.0 (/ (or (-> answers last :usage :totalTokens) 0) (:ctx-size coding)))}))

(defn current
  "What runs now: the index of the part, the done steps in it, and a text."
  [{:keys [id engine image-args] :as v} plan state]
  (when-let [{:keys [start command log]} (server v)]
    (let [{:keys [writing]} (log-facts log)
          new-events (for [f (fs/glob (path "coding/work") (str id "-*/events.jsonl"))
                           :when (> (modified (str f)) start)]
                       (str f))
          index (fn [pred] (first (keep-indexed #(when (pred %2) %1) plan)))]
      (if-let [events (when (seq new-events) (apply max-key modified new-events))]
        (let [[_ task suffix] (re-find (re-pattern (str (java.util.regex.Pattern/quote id) "-(.+?)(-run\\d+)?$"))
                                       (str (fs/file-name (fs/parent events))))
              i (index #(and (= :coding (:part %)) (= suffix (:suffix %))))
              {:keys [turns context] task-start :start} (agent-facts events)
              file (:file (nth plan i))
              done (if (> (modified file) start) (count (:results (read-edn file))) 0)]
          {:index i :done done :elapsed (if task-start (minutes-since task-start) 0)
           :text (str (format "%s: %.1f of max %d minutes, turn %d, context %.0f%% full"
                              task (if task-start (minutes-since task-start) 0.0) (:timeout-min coding) (inc turns) context)
                      (when writing (str "\n      writing: " writing)))})
        (let [sample? (= state "runs sample")
              part (if (and image-args (str/includes? command (str/join " " image-args))) :images :short)
              ;; A plan always has the short tasks.
              i (or (index #(= part (:part %))) 0)
              {:keys [file total]} (if sample?
                                     {:file (path "results/sample" (str id ".edn")) :total (count (:tasks config))}
                                     (nth plan i))
              ;; The results from before this server started are old.
              done (if (> (modified file) start) (count (:results (read-edn file))) 0)]
          (when (< done total)
            {:index i :done (if sample? 0 done) :elapsed 0
             :text (str (when sample? (format "sample: %d of %d answers, " done total))
                        (or (some->> writing (str "writing: ")) (if (= :llama engine) "reading the prompt" "works on an answer")))}))))))

;; ---- The queue of the test command

(defn test-state
  "What the test command does now. Nil when it does not run."
  []
  (let [{:keys [pid] :as state} (read-edn (path "logs/test.edn"))]
    (when (and pid (.isPresent (java.lang.ProcessHandle/of pid))) state)))

(defn speeds
  "The results of a variant from the newest speed comparison that contains it."
  [id]
  (->> (fs/glob (path "results/speed") "*.edn") (map str) (sort-by (comp - modified))
       (map #(filter (fn [r] (= id (:variant r))) (:results (read-edn %))))
       (filter seq) first))

;; ---- The view

(defn bar [done total width]
  (let [n (if (pos? total) (long (* width (/ done total))) 0)]
    (str (str/join (repeat n "█")) (str/join (repeat (- width n) "░")))))

(defn duration [minutes]
  (if (< minutes 90) (format "%.0f minutes" (double minutes)) (format "%.1f hours" (/ minutes 60.0))))

(defn view [v {:keys [queue id state]}]
  (let [plan (vec (parts v))
        now-running (current v plan state)
        rows (map-indexed
              (fn [i {:keys [file] :as part}]
                (let [running? (= i (:index now-running))
                      ;; While a part runs again, its old results do not count.
                      results (when-not (and running? (zero? (:done now-running)))
                                (:results (read-edn file)))
                      done (if running? (:done now-running) (min (:total part) (count results)))]
                  (assoc part :running? running? :results results :done done)))
              plan)
        ;; The model's own average is the best estimate.
        own (into {} (for [[part rs] (group-by :part rows)
                           :let [ms (map step-minutes (mapcat :results rs))] :when (seq ms)]
                       [part (/ (reduce + ms) (count ms))]))
        estimate #(or (own (:part %)) (@median-minutes (:part %)) 1)
        all (reduce + (map #(* (:total %) (estimate %)) rows))
        left (max 0 (- (reduce + (map #(* (- (:total %) (:done %)) (estimate %)) rows))
                       (if now-running (min (:elapsed now-running) (estimate (nth rows (:index now-running)))) 0)))
        share (if (pos? all) (- 1 (/ left all)) 0)]
    (str (:id v) "\n\n"
         (format "  %-14s %s %3.0f%%   %s\n\n" "whole test" (bar share 1 30) (* 100.0 share)
                 (cond (zero? left) "complete"
                       now-running (str "about " (duration left) " left")
                       ;; A pause or a wait is normal, so say it at the top.
                       queue (str "about " (duration left) " left\n  ⏸ " state)
                       :else (str "nothing runs now, about " (duration left) " of work left")))
         (str/join "\n"
                   (for [{:keys [label total done results running?]} rows]
                     (str (format "%s %-14s %s %2d/%-2d  " (if running? "▶" " ") label (bar done total 12) done total)
                          (if (= :coding (:part (first (filter #(= label (:label %)) rows))))
                            (str/join "  " (for [r results]
                                             (format "%s %s %.0f min" (if (passed? r) "✅" "❌") (:task r) (double (:minutes r)))))
                            ;; The results are in the order of the tasks.
                            (str/join "  " (for [rs (partition-by :task results)]
                                             (str (:task (first rs)) " " (str/join (map #(if (passed? %) "✅" "❌") rs))))))
                          (when running? (str "\n    ▸ " (:text now-running))))))
         (when-let [rs (seq (speeds (:id v)))]
           (format "\n  %-14s writing %.1f tokens/s, reading %.0f (average of %d rounds, without draft models)" "speed"
                   (/ (reduce + (map :write-tps rs)) (count rs)) (/ (reduce + (map :read-tps rs)) (count rs)) (count rs)))
         (when queue
           (str "\n\n  queue: " (str/join "  " (map #(if (= id %) (str "▶ " %) %) queue)) "\n  now:   " id " " state))
         "\n\n  The time left is an estimate. " (str/replace (str (java.time.LocalTime/now)) #"\..*" ""))))

(let [args (remove #{"once"} *command-line-args*)
      once? (or (some #{"once"} *command-line-args*) (nil? (System/console)))
      newest (fn [] (some->> (fs/glob (path "logs") "*.log")
                             (filter #(variants (fs/strip-ext (fs/file-name %))))
                             seq (apply max-key #(modified (str %))) fs/file-name fs/strip-ext))
      id (first args)]
  (when (and id (not (variants id)))
    (println "error: unknown variant" id "\nVariants:" (str/join " " (sort (keys variants))))
    (System/exit 1))
  (loop []
    ;; The settings of a model can change while the status is open.
    (alter-var-root #'variants (constantly (read-variants)))
    (let [state (test-state)
          v (variants (or id (:id state) (newest)))
          text (if v (view v state) "No test ran yet.")]
      (when-not once? (print "\u001b[H\u001b[2J"))
      (println text)
      (flush)
      (when-not once? (Thread/sleep 5000) (recur)))))
