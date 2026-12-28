#!/usr/bin/env bb
;; Build a patched llama.cpp and run the LoyalAI/loyal-6gb model.
;; Usage: bb loyal/scripts/loyal.clj <command> [key value ...]
;; Settings are in loyal/config.edn.
(ns loyal
  (:require [babashka.fs :as fs]
            [babashka.http-client :as http]
            [babashka.process :as p]
            [cheshire.core :as json]
            [clojure.edn :as edn]
            [clojure.string :as str]))

(def root (str (fs/parent (fs/parent (fs/absolutize *file*)))))
(def config (edn/read-string (slurp (str (fs/path root "config.edn")))))

(defn path [& parts] (str (apply fs/path root parts)))

(defn sh
  "Run a command in the project folder. Stop on a non-zero exit."
  [& args]
  (apply p/shell {:dir root} args))

(defn sh-out
  "Run a command and return its trimmed stdout."
  [& args]
  (str/trim (:out (apply p/shell {:dir root :out :string} args))))

(defn hf [& args]
  (apply sh-out "uvx" "-q" "--from" "huggingface_hub" "hf" args))

(defn perf-cores []
  (parse-long (sh-out "sysctl" "-n" "hw.perflevel0.physicalcpu")))

(defn resolve-threads [t]
  (if (= t :perf-cores) (perf-cores) t))

(defn fail [msg]
  (binding [*out* *err*] (println "error:" msg))
  (System/exit 1))

;; ---- Setup steps

(defn check-tools []
  (doseq [tool ["git" "cmake" "uvx" "curl"]]
    (if-let [found (fs/which tool)]
      (println (format "%-6s %s" tool found))
      (fail (str tool " is missing")))))

(defn fetch-runtime []
  (hf "download" "--quiet" (get-in config [:model :repo])
      "--revision" (get-in config [:model :revision]) "--include" "runtime/*" "--local-dir" root)
  (doseq [f (fs/list-dir (path (get-in config [:runtime :dir])))]
    (println (format "%8d  %s" (fs/size f) (fs/file-name f))))
  (println "base commit:" (str/trim (slurp (path (get-in config [:runtime :commit-file]))))))

(defn link-model
  "Find the GGUF in the Hugging Face cache (download it if missing) and link it."
  []
  (let [{:keys [repo revision file link]} (:model config)
        gguf (last (str/split-lines (hf "download" "--quiet" "--revision" revision repo file)))
        target (path link)]
    (fs/create-dirs (fs/parent target))
    (fs/delete-if-exists target)
    (fs/create-sym-link target gguf)
    (println link "->" gguf)
    (println (format "%.2f GiB" (/ (fs/size gguf) (Math/pow 2 30))))))

(defn clone-llama []
  (let [{:keys [repo dir]} (:llama config)
        commit (str/trim (slurp (path (get-in config [:runtime :commit-file]))))]
    (when-not (fs/exists? (path dir ".git"))
      (sh "git" "clone" repo dir))
    (p/shell {:dir (path dir) :continue true :err :string} "git" "fetch" "--quiet" "origin" commit)
    (p/shell {:dir (path dir)} "git" "checkout" "--quiet" commit)
    (p/shell {:dir (path dir)} "git" "--no-pager" "log" "-1" "--oneline")))

(defn patch-llama
  "Apply each patch once. Do nothing for a patch that is already applied."
  []
  (let [dir (path (get-in config [:llama :dir]))]
    (doseq [file (get-in config [:runtime :patch-files])
            :let [patch (path file)
                  applied? (zero? (:exit (p/shell {:dir dir :continue true :err :string :out :string}
                                                  "git" "apply" "--reverse" "--check" patch)))]]
      (when-not applied?
        (p/shell {:dir dir} "git" "apply" patch))
      (println (if applied? "already applied:" "applied:") file))
    (p/shell {:dir dir} "git" "--no-pager" "diff" "--shortstat")))

(defn test-metal
  "Compare the Metal matrix kernels with the CPU for the TQ1_0 type."
  []
  (let [dir (path (get-in config [:llama :dir]))]
    (p/shell {:dir dir} "cmake" "--build" "build" "-j" (sh-out "sysctl" "-n" "hw.ncpu")
             "--target" "test-backend-ops")
    (doseq [op ["MUL_MAT" "MUL_MAT_ID" "GET_ROWS"]]
      (let [{:keys [out]} (p/shell {:dir dir :continue true :out :string :err :string}
                                   "build/bin/test-backend-ops" "test" "-b" "MTL0" "-o" op "-p" "tq1_0")
            [_ passed total] (re-find #"(\d+)/(\d+) tests passed" out)]
        (println op (str passed "/" total) "tests passed")
        (when (or (nil? total) (= total "0") (not= passed total))
          (fail (str op " test failed")))))))

(defn build-llama []
  (let [{:keys [dir cmake-flags server]} (:llama config)
        dir (path dir)]
    (apply p/shell {:dir dir} "cmake" "-B" "build" cmake-flags)
    (p/shell {:dir dir} "cmake" "--build" "build" "-j" (sh-out "sysctl" "-n" "hw.ncpu")
             "--target" "llama-server")
    (sh (path server) "--version")))

(defn setup []
  (doseq [[label step] [["check-tools" check-tools] ["fetch-runtime" fetch-runtime]
                        ["link-model" link-model] ["clone-llama" clone-llama]
                        ["patch-llama" patch-llama] ["build-llama" build-llama]]]
    (println (str "\n== " label))
    (step)))

;; ---- Server

(defn server-args
  "llama-server arguments for the settings map opts."
  [{:keys [host port ctx-size gpu-layers threads sampling?]}]
  (let [{:keys [temp top-p top-k min-p presence-penalty]} (:sampling config)]
    (cond-> [(path (get-in config [:llama :server]))
             "--model" (path (get-in config [:model :link]))
             "--alias" "loyal"
             "--ctx-size" ctx-size
             "--gpu-layers" gpu-layers
             "--threads" (resolve-threads threads)
             "--flash-attn" "on"
             "--jinja"
             "--reasoning-format" "deepseek"
             "--host" host
             "--port" port]
      sampling? (into ["--temp" temp "--top-p" top-p "--top-k" top-k
                       "--min-p" min-p "--presence-penalty" presence-penalty])
      true (->> (mapv str)))))

(defn wait-ready [proc {:keys [host port ready-timeout-s]} log]
  (let [url (format "http://%s:%d/health" host port)]
    (loop [n ready-timeout-s]
      (cond
        (not (p/alive? proc))
        (do (println (str/join "\n" (take-last 30 (fs/read-all-lines log))))
            (fail "llama-server stopped before it was ready"))
        (zero? n) (fail "llama-server is not ready after the timeout")
        (= 200 (:status (try (http/get url {:throw false}) (catch Exception _ nil)))) :ready
        :else (do (Thread/sleep 1000) (recur (dec n)))))))

(defn timings
  "The prompt and decode timing lines from the server log."
  [log]
  (->> (fs/read-all-lines log)
       (filter #(re-find #"(prompt eval|\s{2,}eval) time" %))
       (take-last 2)
       (map #(str/trim (str/replace % #"^.*task \d+ \| " "")))))

(defn ask [{:keys [host port max-tokens prompt]}]
  (let [{:keys [temp top-p top-k]} (:sampling config)
        resp (http/post (format "http://%s:%d/v1/chat/completions" host port)
                        {:headers {"Content-Type" "application/json"}
                         :body (json/generate-string
                                {:model "loyal" :max_tokens max-tokens
                                 :temperature temp :top_p top-p :top_k top-k
                                 :messages [{:role "user" :content prompt}]})
                         :timeout (* 20 60 1000)})]
    (get-in (json/parse-string (:body resp) true) [:choices 0 :message])))

(defn with-server
  "Start llama-server with opts, call f, then stop the server."
  [opts log f]
  (fs/create-dirs (fs/parent log))
  (let [proc (apply p/process {:dir root :out (fs/file log) :err :out} (server-args opts))]
    (try
      (wait-ready proc opts log)
      (f)
      (finally (p/destroy-tree proc) @proc))))

(defn smoke [overrides]
  (let [opts (merge (:smoke config) overrides)
        log (path "logs" "smoke-test.log")]
    (println "gpu-layers" (:gpu-layers opts) "threads" (resolve-threads (:threads opts)))
    (with-server opts log
      (fn []
        (let [{:keys [content reasoning_content]} (ask opts)]
          (println "reasoning:" (subs (or reasoning_content "") 0 (min 300 (count (or reasoning_content "")))))
          (println "answer:" content))))
    (run! println (timings log))))

(defn bench []
  (doseq [setting (:bench config)]
    (smoke setting)
    (println)))

(defn serve []
  (let [opts (assoc (:serve config) :sampling? true)]
    (println (format "chat: http://%s:%d  api: http://%s:%d/v1"
                     (:host opts) (:port opts) (:host opts) (:port opts)))
    (apply p/exec (server-args opts))))

;; ---- Entry point

(defn parse-overrides
  "Read key value pairs, such as gpu-layers 0 threads 4, into a map."
  [args]
  (into {} (for [[k v] (partition 2 args)]
             [(keyword k) (edn/read-string v)])))

(def commands
  {"check-tools" check-tools "fetch-runtime" fetch-runtime "link-model" link-model
   "clone-llama" clone-llama "patch-llama" patch-llama "build-llama" build-llama "test-metal" test-metal
   "setup" setup "bench" bench "serve" serve})

(let [[cmd & args] *command-line-args*]
  (cond
    (= cmd "smoke") (smoke (parse-overrides args))
    (commands cmd) ((commands cmd))
    :else (do (println "commands:" (str/join " " (sort (conj (keys commands) "smoke"))))
              (System/exit (if cmd 1 0)))))
