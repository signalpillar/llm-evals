#!/usr/bin/env bb
;; Run Muse Glimmer 1.5 locally and compare it with Loyal 6GB.
;; Usage: bb scripts/glimmer.clj <command>
;; Settings are in config.edn.
(ns glimmer
  (:require [babashka.fs :as fs]
            [babashka.http-client :as http]
            [babashka.process :as p]
            [cheshire.core :as json]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(def root (str (fs/parent (fs/parent (fs/absolutize *file*)))))
(def config (edn/read-string (slurp (str (fs/path root "config.edn")))))

(defn path [& parts] (str (apply fs/path root parts)))

(defn sh-out [& args]
  (str/trim (:out (apply p/shell {:dir root :out :string} args))))

(defn fail [msg]
  (binding [*out* *err*] (println "error:" msg))
  (System/exit 1))

;; ---- Setup steps

(defn check-tools []
  (doseq [tool ["git" "cmake" "uvx" "python3"]]
    (if-let [found (fs/which tool)]
      (println (format "%-8s %s" tool found))
      (fail (str tool " is missing")))))

(defn fetch-models
  "Download the pinned GGUF files to the Hugging Face cache and link them into model/."
  []
  (do
    (fs/create-dirs (path "model"))
    (doseq [{:keys [repo revision files]} (:models config)
            file files]
      (let [gguf (last (str/split-lines
                        (sh-out "uvx" "-q" "--from" "huggingface_hub" "hf" "download"
                                "--quiet" "--revision" revision repo file)))
            link (path "model" file)]
        (fs/delete-if-exists link)
        (fs/create-sym-link link gguf)
        (println (format "%.2f GiB  model/%s" (/ (fs/size gguf) (Math/pow 2 30)) file))))))

(defn clone-llama []
  (let [{:keys [repo tag]} (:llama config)
        dir (path "llama.cpp")]
    (when-not (fs/exists? (path "llama.cpp" ".git"))
      (p/shell {:dir root} "git" "clone" "--quiet" "--depth" "1" "--branch" tag repo dir))
    (p/shell {:dir dir} "git" "fetch" "--quiet" "--depth" "1" "origin" "tag" tag)
    (p/shell {:dir dir} "git" "-c" "advice.detachedHead=false" "checkout" "--quiet" tag)
    (p/shell {:dir dir} "git" "--no-pager" "log" "-1" "--oneline")))

(defn build-llama []
  (let [dir (path "llama.cpp")]
    (apply p/shell {:dir dir} "cmake" "-B" "build" (get-in config [:llama :cmake-flags]))
    (p/shell {:dir dir} "cmake" "--build" "build" "-j" (sh-out "sysctl" "-n" "hw.ncpu")
             "--target" "llama-server")
    (p/shell {:dir dir} "build/bin/llama-server" "--version")))

(defn setup []
  (doseq [[label step] [["check-tools" check-tools] ["clone-llama" clone-llama]
                        ["build-llama" build-llama] ["fetch-models" fetch-models]]]
    (println (str "\n== " label))
    (step)))

;; ---- Servers

(def server (:server config))
(def base-url (format "http://%s:%d" (:host server) (:port server)))

(defn server-command [{:keys [engine bin model args model-options]}]
  (let [{:keys [host port ctx-size threads]} server]
    (mapv str
          (case engine
            :llama (concat [(path bin) "--model" model "--alias" "local"
                            "--ctx-size" ctx-size "--parallel" 1 "--threads" threads
                            "--gpu-layers" 999 "--flash-attn" "on" "--jinja"
                            "--host" host "--port" port]
                           args)
            :oxinfer ["oxinfer" "serve" "--host" host "--port" port "--no-tls" "--no-open"
                      "--no-auto-update" "--no-update-check" "--no-auto-models" "--no-cluster"
                      "--prompt-cache" "none" "--parallel" 1 "--preload"
                      "--model" (str "local=" model ",max_context=" ctx-size
                                     (when model-options (str "," model-options)))]))))

(defn ready? [engine]
  (= 200 (:status (try (http/get (str base-url (if (= engine :llama) "/health" "/v1/models"))
                                 {:throw false})
                       (catch Exception _ nil)))))

(defn with-server [{:keys [id engine] :as variant} f]
  (when (ready? engine) (fail (str base-url " is already in use")))
  (fs/create-dirs (path "logs"))
  (let [log (path "logs" (str id ".log"))
        proc (apply p/process {:dir root :out (io/file log) :err :out} (server-command variant))]
    (try
      (loop [n (:ready-timeout-s server)]
        (cond
          (not (p/alive? proc)) (fail (str id " stopped at start, see " log))
          (zero? n) (fail (str id " is not ready after the timeout"))
          (ready? engine) :ready
          :else (do (Thread/sleep 1000) (recur (dec n)))))
      (f)
      (finally (p/destroy-tree proc) (deref proc 30000 nil)))))

;; ---- Requests

(defn now [] (/ (System/nanoTime) 1e9))

(defn chat
  "Send a streaming request. Time it in the client, in the same way for each engine."
  [body]
  (let [start (now)
        resp (http/post (str base-url "/v1/chat/completions")
                        {:headers {"Content-Type" "application/json"}
                         :body (json/generate-string
                                (assoc body :model "local" :stream true
                                       :stream_options {:include_usage true}))
                         :as :stream :throw false :timeout (* 60 60 1000)})]
    (when (not= 200 (:status resp))
      (fail (str "HTTP " (:status resp) " " (slurp (:body resp)))))
    (with-open [rdr (io/reader (:body resp))]
      (loop [lines (line-seq rdr)
             acc {:content "" :reasoning "" :tools {} :first nil :last nil :usage nil :finish nil}]
        (let [line (first lines)]
          (if (or (nil? line) (= line "data: [DONE]"))
            (let [{:keys [first last usage]} acc
                  {:keys [prompt_tokens completion_tokens]} usage]
              (assoc (select-keys acc [:content :reasoning :finish])
                     :tools (vec (vals (:tools acc)))
                     :prompt-tokens prompt_tokens
                     :tokens completion_tokens
                     :ttft-s (when first (- first start))
                     :total-s (- (now) start)
                     :decode-tps (when (and first last completion_tokens (> last first))
                                   (/ (dec completion_tokens) (- last first)))))
            (recur (rest lines)
                   (if-not (str/starts-with? line "data: ")
                     acc
                     (let [event (json/parse-string (subs line 6) true)
                           choice (-> event :choices clojure.core/first)
                           {:keys [content reasoning_content reasoning tool_calls]} (:delta choice)
                           output? (or (seq content) (seq reasoning_content) (seq reasoning) (seq tool_calls))
                           t (now)]
                       (cond-> acc
                         (:usage event) (assoc :usage (:usage event))
                         (:finish_reason choice) (assoc :finish (:finish_reason choice))
                         output? (assoc :last t)
                         (and output? (nil? (:first acc))) (assoc :first t)
                         content (update :content str content)
                         (or reasoning_content reasoning) (update :reasoning str (or reasoning_content reasoning))
                         tool_calls (update :tools
                                            (fn [m]
                                              (reduce (fn [m {:keys [index function]}]
                                                        (-> m
                                                            (update-in [(or index 0) :name] str (:name function))
                                                            (update-in [(or index 0) :arguments] str (:arguments function))))
                                                      m tool_calls)))))))))))))

;; ---- Checks

(defn long-log
  "A fixed log of 150 lines. One billing entry has the status FAILED."
  []
  (str/join "\n"
            (for [i (range 150)
                  :let [target? (= i 97)
                        service (if target? "billing" (nth ["auth" "billing" "search" "mail"] (mod i 4)))
                        failed? (or target? (and (not= service "billing") (zero? (mod i 11))))]]
              (format "2026-12-01T10:%02d:%02dZ service=%s id=%s status=%s ms=%d"
                      (quot i 60) (mod i 60) service
                      (if target? "req-7f3a9" (format "req-%05x" (mod (* (inc i) 7919) 1048576)))
                      (if failed? "FAILED" "OK") (+ 12 (mod (* i 37) 400))))))

(defn run-python
  "Run model code in a macOS sandbox without network or file writes."
  [code asserts]
  (let [f (str (fs/create-temp-file {:suffix ".py"}))]
    (spit f (str code "\n" asserts "\n"))
    (try
      (zero? (:exit (deref (p/process {:out :string :err :string}
                                      "sandbox-exec" "-p"
                                      "(version 1)(allow default)(deny network*)(deny file-write*)"
                                      "python3" "-I" "-B" f)
                           20000 {:exit 1})))
      (finally (fs/delete f)))))

(defn passed? [[kind a b] {:keys [content tools]}]
  (case kind
    :regex (boolean (re-find (re-pattern a) content))
    :python (run-python (or (last (map second (re-seq #"(?s)```(?:python)?\n(.*?)```" content))) content) a)
    :tool (boolean (some #(and (= a (:name %)) (re-find (re-pattern b) (str (:arguments %)))) tools))))

;; ---- Comparison

(defn conditions []
  {:power (second (re-find #"'(.*)'" (sh-out "pmset" "-g" "batt")))
   :low-power-mode (= "1" (second (re-find #"lowpowermode\s+(\d)" (sh-out "pmset" "-g"))))
   :free-memory (second (re-find #"free percentage: (\d+%)" (sh-out "memory_pressure" "-Q")))
   :swap-used (second (re-find #"used = (\S+)" (sh-out "sysctl" "vm.swapusage")))})

(defn compare-variant [{:keys [id request runs] :or {runs 1} :as variant}]
  (println "\n==" id)
  (with-server variant
    (fn []
      (chat (merge request {:messages [{:role "user" :content "Say hi."}] :max_tokens 16}))
      (let [results
            (vec (for [{:keys [prompt tools check] :as task} (:tasks config)
                       run (range runs)]
                   (let [content (if (:long-log task) (str (long-log) "\n\n" prompt) prompt)
                         r (chat (cond-> (merge (update (:request config) :seed + run) request
                                                {:messages [{:role "user" :content content}]})
                                   tools (assoc :tools tools)))
                         r (assoc r :task (:id task) :passed (passed? check r))]
                     (println (format "%-9s %-4s %5d tokens %6.1f tok/s  first token %5.1f s  total %6.1f s"
                                      (:id task) (if (:passed r) "PASS" "FAIL") (or (:tokens r) 0)
                                      (double (or (:decode-tps r) 0)) (double (or (:ttft-s r) 0))
                                      (double (:total-s r))))
                     r)))]
        (fs/create-dirs (path "results"))
        (spit (path "results" (str id ".edn"))
              (with-out-str ((requiring-resolve 'clojure.pprint/pprint)
                             {:variant id :conditions (conditions) :results results})))))))

(defn compare-all [ids]
  (doseq [v (:variants config)
          :when (or (empty? ids) (some #{(:id v)} ids))]
    (compare-variant v)))

;; ---- Report

(defn report
  "Print a Markdown table from the files in results/."
  []
  (println "| Variant | Passed | Decode (tokens/s) | Prompt, long-log (tokens/s) | Output tokens per run | Time per run (min) |")
  (println "|---|---:|---:|---:|---:|---:|")
  (doseq [{:keys [id]} (:variants config)
          :let [f (path "results" (str id ".edn"))]
          :when (fs/exists? f)
          :let [rs (:results (edn/read-string (slurp f)))
                sum #(reduce + (map % rs))
                runs (/ (count rs) (count (:tasks config)))
                long-log (first (filter #(= "long-log" (:task %)) rs))]]
    (println (format "| %s | %d of %d | %.1f | %.0f | %d | %.1f |"
                     id (count (filter :passed rs)) (count rs)
                     (/ (sum :tokens) (- (sum :total-s) (sum :ttft-s)))
                     (/ (:prompt-tokens long-log) (:ttft-s long-log))
                     (long (/ (sum :tokens) runs)) (/ (sum :total-s) runs 60.0)))))

;; ---- Use the model

(defn serve
  "Run one variant in the foreground on the :serve port."
  [[id]]
  (let [{:keys [port variant]} (:serve config)
        id (or id variant)
        v (first (filter #(= id (:id %)) (:variants config)))]
    (when-not v (fail (str "unknown variant " id)))
    (println (format "%s: http://127.0.0.1:%d  API: http://127.0.0.1:%d/v1" id port port))
    (let [cmd (server-command v)
          i (.indexOf cmd "--port")]
      (apply p/exec {:dir root} (assoc cmd (inc i) (str port))))))

;; ---- Entry point

(def commands
  {"check-tools" check-tools "fetch-models" fetch-models "clone-llama" clone-llama
   "build-llama" build-llama "setup" setup "report" report})

(let [[cmd & args] *command-line-args*]
  (cond
    (= cmd "compare") (compare-all args)
    (= cmd "serve") (serve args)
    (commands cmd) ((commands cmd))
    :else (do (println "commands:" (str/join " " (sort (conj (keys commands) "compare" "serve"))))
              (System/exit (if cmd 1 0)))))
