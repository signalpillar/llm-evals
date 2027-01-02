#!/usr/bin/env bb
;; Run local models on the same tasks and compare them.
;; Usage: bb scripts/evals.clj <command> [args]
;; Shared settings are in config.edn. Each model has a file in models/.
(ns evals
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

(def models
  "Model definitions by file name, such as glimmer for models/glimmer.edn."
  (into (sorted-map)
        (for [f (fs/glob (path "models") "*.edn")]
          [(fs/strip-ext (fs/file-name f)) (edn/read-string (slurp (str f)))])))

(def variants
  (vec (for [[model {:keys [request variants]}] models
             v variants]
         (-> v
             (assoc :model-id model)
             (update :request #(merge request %))))))

(defn sh-out [& args]
  (str/trim (:out (apply p/shell {:dir root :out :string} args))))

(defn fail [msg]
  (binding [*out* *err*] (println "error:" msg))
  (System/exit 1))

;; ---- Setup steps

(defn check-tools [tools]
  (doseq [tool tools]
    (if-let [found (fs/which tool)]
      (println (format "%-8s %s" tool found))
      (fail (str tool " is missing")))))

(defn neutrino-sandbox
  "Command prefix that runs a program in the Neutrino sandbox with an empty environment."
  []
  (let [home (path "engines/neutrino-home")
        venv (path "engines/neutrino-venv")
        ;; The real files are in the shared Hugging Face cache. Permit only these two.
        real (fn [f] (let [link (path "model" f)] (if (fs/exists? link) (fs/real-path link) link)))
        param (fn [k v] ["-D" (str k "=" v)])]
    (fs/create-dirs home)
    (concat ["/usr/bin/env" "-i" "PATH=/usr/bin:/bin:/usr/sbin:/sbin" (str "HOME=" home) (str "FERMION_HOME=" home)
             (str "FERMION_MODEL_DIR=" (path "model")) "FERMION_NO_UPDATE_CHECK=1" "HF_HUB_OFFLINE=1"
             "/usr/bin/sandbox-exec"]
            (param "HOME" home) (param "VENV" venv)
            (param "PYTHON" (fs/parent (fs/parent (fs/real-path (fs/path venv "bin/python")))))
            (param "MODEL" (path "model"))
            (param "WEIGHTS" (real "neutrino-2-mac.weights"))
            (param "DRAFT" (real "neutrino-2-draft-mac-v4.weights"))
            ["-f" (path "engines/neutrino.sb")])))

(defn check-sandbox
  "Prove that the Neutrino sandbox blocks user files and the internet."
  []
  (doseq [[what want cmd] [["list the home folder" false ["/bin/ls" (str (fs/home))]]
                           ["list ~/.ssh" false ["/bin/ls" (str (fs/path (fs/home) ".ssh"))]]
                           ["read the project files" false ["/bin/cat" (path "README.md")]]
                           ["write in the project" false ["/usr/bin/touch" (path "sandbox-probe")]]
                           ["open an internet connection" false ["/usr/bin/nc" "-z" "-G" "3" "1.1.1.1" "443"]]
                           ["get a web page" false ["/usr/bin/curl" "-sS" "-m" "5" "https://huggingface.co"]]
                           ["write in its own folder" true ["/usr/bin/touch" (path "engines/neutrino-home/probe")]]]]
    (let [ok? (zero? (:exit @(apply p/process {:out :string :err :string} (concat (neutrino-sandbox) cmd))))]
      (if (= ok? want)
        (println (format "%-28s %s" what (if ok? "allowed" "blocked")))
        (fail (str "The sandbox is not correct: " what))))))

(defn install-neutrino
  "Install the Neutrino-2 runtime from wheels only, so that no package code runs, then check the sandbox."
  []
  (let [venv (path "engines/neutrino-venv")]
    (when-not (fs/exists? venv) (p/shell "uv" "venv" "-q" "--python" "3.13" venv))
    (p/shell "uv" "pip" "install" "-q" "--only-binary" ":all:"
             "--python" (str venv "/bin/python") "-r" (path "engines/neutrino.txt"))
    (check-sandbox)))

(defn oxil-sandbox
  "Command prefix that runs a program in the OXIL sandbox with an empty environment."
  []
  (let [home (path "engines/oxil-home")
        param (fn [k v] ["-D" (str k "=" v)])]
    (fs/create-dirs home)
    (concat ["/usr/bin/env" "-i" "PATH=/usr/bin:/bin:/usr/sbin:/sbin" (str "HOME=" home)
             "OXIL_NO_UPDATE_CHECK=1" "DO_NOT_TRACK=1" "/usr/bin/sandbox-exec"]
            (param "HOME" home) (param "BIN" (path "engines/oxil")) (param "MODEL" (path "model"))
            (param "HUB" (str (fs/path (fs/home) ".cache/huggingface/hub")))
            ["-f" (path "engines/oxil.sb")])))

(defn install-oxil
  "Get the pinned OXIL release, check its hash, and check that it accepts the installed mlx."
  []
  (let [{:keys [url sha256]} (:oxil config)
        dir (path "engines/oxil")
        file (str dir "/oxil.tar.gz")]
    (fs/create-dirs dir)
    (p/shell "curl" "-fsSL" "-o" file url)
    (when-not (= sha256 (first (str/split (sh-out "shasum" "-a" "256" file) #"\s+")))
      (fail "the hash of the OXIL release is not correct"))
    (p/shell "tar" "-C" dir "--strip-components" "1" "-xzf" file)
    (fs/delete file)
    (when-not (zero? (:exit @(apply p/process {:out :inherit :err :inherit :dir "/"}
                                    (concat (oxil-sandbox) [(str dir "/oxil-server") "--check-mlx"]))))
      (fail "OXIL needs mlx 0.33.0 or later. Run: brew install mlx"))))

(defn install-litert
  "Install Google's LiteRT-LM at the pinned versions into engines/litert-venv."
  []
  (let [venv (path "engines/litert-venv")]
    (when-not (fs/exists? venv) (p/shell "uv" "venv" "-q" "--python" "3.13" venv))
    (p/shell "uv" "pip" "install" "-q" "--prerelease" "allow"
             "--python" (str venv "/bin/python") "-r" (path "engines/litert.txt"))
    (p/shell (str venv "/bin/litert-lm") "--version")))

(defn fetch-models
  "Download the pinned files to the Hugging Face cache and link them into model/.
  Without ids, get the files of all models."
  [ids]
  (do
    (fs/create-dirs (path "model"))
    (doseq [[id {:keys [downloads]}] models
            :when (or (empty? ids) (some #{id} ids))
            {:keys [repo revision files dir]} downloads
            file files]
      (let [gguf (last (str/split-lines
                        (sh-out "uvx" "-q" "--from" "huggingface_hub" "hf" "download"
                                "--quiet" "--revision" revision repo file)))
            file (str (some-> dir (str "/")) file)
            link (path "model" file)]
        (fs/create-dirs (fs/parent link))
        (fs/delete-if-exists link)
        (fs/create-sym-link link gguf)
        (println (format "%.2f GiB  model/%s" (/ (fs/size gguf) (Math/pow 2 30)) file))))))

(defn downloaded?
  "True when all files of a model are in model/. A download with :dir has its own folder there."
  [model-id]
  (every? (fn [{:keys [dir files]}] (every? #(fs/exists? (path "model" (or dir "") %)) files))
          (:downloads (models model-id))))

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
             "--target" "llama-server" "llama-bench")
    (p/shell {:dir dir} "build/bin/llama-server" "--version")))

(defn setup-steps
  "The setup steps that a model needs, in sequence."
  [id {:keys [setup variants]}]
  (let [engines (set (map :engine variants))
        own-server? (every? :bin variants)]
    (concat (when (and (:llama engines) (not own-server?))
              [["build llama.cpp" #(do (check-tools ["git" "cmake"]) (clone-llama) (build-llama))]])
            (when (:litert engines) [["install LiteRT-LM" install-litert]])
            (when (:oxil engines) [["install OXIL" install-oxil]])
            (when setup [[(str "run " (str/join " " setup)) #(apply p/shell {:dir root} setup)]])
            [[(str "download " id) #(fetch-models [id])]]
            ;; Its sandbox permits the real weight files, so install it after the download.
            (when (:neutrino engines) [["install Neutrino-2" install-neutrino]])
            (when (:oxinfer engines)
              [["check oxinfer" #(println (or (some-> (fs/which "oxinfer") str)
                                              "oxinfer is missing: the oxinfer variants do not run"))]]))))

(defn setup
  "Install all that the given models need. Without ids, set up all models."
  [ids]
  (doseq [id ids :when (not (models id))]
    (fail (str "unknown model " id ". Models: " (str/join " " (keys models)))))
  (check-tools ["uv" "uvx" "python3"])
  (loop [steps (mapcat (fn [id] (setup-steps id (models id))) (or (seq ids) (keys models))), done #{}]
    (when-let [[[label step] & more] (seq steps)]
      (when-not (done label)
        (println (str "\n== " label))
        (step))
      (recur more (conj done label)))))

;; ---- Servers

(def server (:server config))
(def base-url (format "http://%s:%d" (:host server) (:port server)))

(defn server-command [{:keys [engine bin model args model-options] :as variant}]
  (let [{:keys [host port threads]} server
        ctx-size (or (:ctx-size variant) (:ctx-size server))]
    (mapv str
          (case engine
            ;; Do not set --flash-attn on: with Inkling it moves work to the CPU and halves the speed.
            :llama (concat [(path (or bin (get-in config [:llama :server]))) "--model" model "--alias" (or (:alias variant) "local")
                            "--ctx-size" ctx-size "--parallel" 1 "--threads" threads
                            "--gpu-layers" 999 "--jinja"
                            "--host" host "--port" port]
                           args)
            :litert [(path "engines/litert-venv/bin/litert-lm") "serve" "--config" (path "engines/litert.json")
                     "--host" host "--port" port]
            ;; The default ceiling cuts each answer at 4,096 tokens.
            :neutrino (concat (neutrino-sandbox)
                              [(path "engines/neutrino-venv/bin/python") (path "engines/neutrino-venv/bin/fermion")
                               "serve" "neutrino-2" "--ctx" ctx-size "--max-new-ceiling" 16384
                               "--host" host "--port" port]
                              args)
            ;; It has no option for the context size. The agent stops at its own limit.
            :oxil (concat (oxil-sandbox)
                          [(path "engines/oxil/oxil-server") "--model-dir" (path model)
                           "--host" host "--port" port "--no-ssd-cache" "--max-batch-size" 1]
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
        proc (apply p/process {:dir root :out (io/file log) :err :out
                               ;; Ctrl-C stops the server too.
                               :shutdown p/destroy-tree}
                     (server-command variant))]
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

(defn tokens-per-second
  "Without :ttft-s, or when the server hides the thinking, the only valid time is the total."
  [hidden-thinking? {:keys [tokens total-s ttft-s decode-tps]}]
  (if (or hidden-thinking? (nil? ttft-s) (nil? decode-tps))
    (when (and tokens (pos? total-s)) (/ tokens total-s))
    decode-tps))

(defn chat
  "Send a streaming request. Time it in the client, in the same way for each engine."
  [body]
  (let [start (now)
        resp (http/post (str base-url "/v1/chat/completions")
                        {:headers {"Content-Type" "application/json"}
                         :body (json/generate-string
                                (assoc (merge {:model "local"} body) :stream true
                                       :stream_options {:include_usage true}))
                         :as :stream :throw false :timeout (* 60 60 1000)})]
    ;; Throw, so that with-server stops the server.
    (when (not= 200 (:status resp))
      (throw (ex-info (str "HTTP " (:status resp) " " (slurp (:body resp))) {})))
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
                           ;; An error of the server, such as too little GPU memory, is not a wrong answer.
                           _ (when (:error event) (throw (ex-info (str "the server stopped the answer: " (:error event)) {})))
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

(defn check-power []
  (when (:low-power-mode (conditions))
    (fail "Low Power Mode is on. It makes the speeds invalid. Turn it off and run again.")))

(defn message-content
  "The prompt of a task, with its long log or its image."
  [{:keys [prompt image] :as task}]
  (cond
    image [{:type "text" :text prompt}
           {:type "image_url"
            :image_url {:url (str "data:image/jpeg;base64,"
                                  (.encodeToString (java.util.Base64/getEncoder) (fs/read-all-bytes (path image))))}}]
    (:long-log task) (str (long-log) "\n\n" prompt)
    :else prompt))

(defn compare-variant
  "Run the tasks with one variant and write results/<dir>/<id>.edn after each answer."
  [{:keys [id request runs hidden-thinking] :or {runs 1} :as variant} tasks dir]
  (println "\n==" id)
  (check-power)
  (with-server variant
    (fn []
      ;; Keep the Mac awake while this process runs.
      (p/process "caffeinate" "-i" "-w" (str (.pid (java.lang.ProcessHandle/current))))
      (chat (merge request {:messages [{:role "user" :content "Say hi."}] :max_tokens 16}))
      (fs/create-dirs (path "results" dir))
      (let [start (conditions)]
        (reduce (fn [results [{:keys [tools check] :as task} run]]
                  (let [content (message-content task)
                         r (chat (cond-> (merge (update (:request config) :seed + run) request
                                                {:messages [{:role "user" :content content}]})
                                   tools (assoc :tools tools)))
                         r (assoc r :task (:id task) :passed (passed? check r))]
                     (println (format "%-9s %-4s %5d tokens %6.1f tok/s  first token %5.1f s  total %6.1f s"
                                      (:id task) (if (:passed r) "PASS" "FAIL") (or (:tokens r) 0)
                                      (double (or (tokens-per-second hidden-thinking r) 0)) (double (or (:ttft-s r) 0))
                                      (double (:total-s r))))
                    (spit (path "results" dir (str id ".edn"))
                          (with-out-str ((requiring-resolve 'clojure.pprint/pprint)
                                         {:variant id :conditions {:start start :end (conditions)}
                                          :results (conj results r)})))
                    (conj results r)))
                []
                (for [task tasks, run (range (or (:runs task) runs))] [task run]))))))

(defn compare-all
  "Run the given models or variants. Without ids, run all."
  [ids]
  (doseq [v variants
          :when (or (empty? ids) (some #(or (= % (:id v)) (= % (:model-id v))) ids))]
    (compare-variant v (:tasks config) "")))

(defn compare-images
  "Run the image tasks with the given models or variants that read images. Without ids, run all of them."
  [ids]
  (doseq [v variants
          :when (and (:image-args v) (or (empty? ids) (some #(or (= % (:id v)) (= % (:model-id v))) ids)))]
    (compare-variant (update v :args concat (:image-args v)) (:image-tasks config) "images")))

;; ---- Coding test

(load-file (path "scripts/coding.clj"))
(load-file (path "scripts/odysseus.clj"))

(defn coding-file [id run] (path "results/coding" (str id (when (> run 1) (str "-run" run)) ".edn")))

(defn code-run
  "Run the given coding tasks once. Results of other tasks in the same file stay, unless all tasks run."
  [{:keys [id] :as v} run task-ids]
  (let [suffix (when (> run 1) (str "-run" run))
        v (assoc v :ctx-size (:ctx-size coding/config))]
    (println "\n==" id "run" run)
    (check-power)
    (with-server v
      (fn []
        (p/process "caffeinate" "-i" "-w" (str (.pid (java.lang.ProcessHandle/current))))
        ;; Save after each task, so that a later error does not lose the finished ones.
        (let [file (coding-file id run)
              start (conditions)
              old (when (fs/exists? file)
                    (remove #(task-ids (:task %)) (:results (edn/read-string (slurp file)))))]
          (reduce (fn [results t]
                    (let [r (coding/run-task (:port server) v t suffix)
                          results (conj (vec (remove #(= (:id t) (:task %)) results)) r)]
                      (spit file (with-out-str ((requiring-resolve 'clojure.pprint/pprint)
                                                {:variant id :run run :project (coding/versions)
                                                 :conditions {:start start :end (conditions)} :results results})))
                      results))
                  (vec old)
                  (filter #(task-ids (:id %)) (:tasks coding/config))))))))

(defn code
  "Run the coding tasks with a variant: code <variant> [task] [run]. Run 2 and later get their own result files."
  [[id & args]]
  (let [run (or (some parse-long args) 1)
        task-id (first (remove parse-long args))
        all (set (map :id (:tasks coding/config)))
        v (first (filter #(= id (:id %)) variants))]
    (when-not v (fail (str "unknown variant " id)))
    (when (and task-id (not (all task-id))) (fail (str "unknown task " task-id)))
    (code-run v run (if task-id #{task-id} all))))

;; ---- The whole test of a model

(defn blockers
  "The reasons why a measurement cannot start now."
  []
  (let [{:keys [power low-power-mode]} (conditions)]
    (cond-> []
      (not= "AC Power" power) (conj "the charger is not connected")
      low-power-mode (conj "Low Power Mode is on")
      (not (str/includes? (sh-out "pmset" "-g" "systemstate") "Graphics")) (conj "the Mac is not fully awake")
      (some #(zero? (:exit (p/sh "nc" "-z" (:host server) (str %)))) [(:port server) (get-in config [:serve :port])])
      (conj "another model runs"))))

(defn note-state
  "Tell the status command what the test does now."
  [queue id state]
  (spit (path "logs/test.edn") (pr-str {:pid (.pid (java.lang.ProcessHandle/current)) :queue queue :id id :state state})))

(defn wait-until-ready [queue id]
  (note-state queue id "starts the next part, after a check that the Mac is free")
  (loop [last-reasons nil, ready 0]
    (let [reasons (seq (blockers))]
      (when (and reasons (not= reasons last-reasons))
        (println "waiting:" (str/join ", " reasons))
        (note-state queue id (str "waits: " (str/join ", " reasons))))
      ;; Two good checks in sequence, because a server can restart.
      (when (or reasons (zero? ready))
        (Thread/sleep 15000)
        (recur reasons (if reasons 0 1))))))

(defn speed
  "Compare the pure speed of llama.cpp variants with llama-bench, in turns and without draft models."
  [ids]
  (let [{:keys [rounds read-tokens write-tokens pause-s]} (:speed config)
        vs (mapv (fn [id] (or (first (filter #(and (= id (:id %)) (= :llama (:engine %)) (not (:bin %))) variants))
                              (fail (str id " is not a llama.cpp variant"))))
                 ids)
        file (path "results/speed" (str (str/join "-vs-" ids) ".edn"))]
    (when (empty? vs) (fail "give one or more variants, for example: speed inkling-iq3s caveling-iq3s"))
    (fs/create-dirs (fs/parent file))
    (println (format "%-20s %8s %8s  tokens/s" "variant" "reading" "writing"))
    (let [results
          (reduce
           (fn [results [n {:keys [id model]}]]
             (wait-until-ready ids id)
             (note-state ids id (format "measures the speed, round %d of %d" n rounds))
             (let [out (:out (p/shell {:dir root :out :string :err (io/file (path "logs/speed.log"))}
                                      (path "llama.cpp/build/bin/llama-bench") "-m" model "-ngl" "99"
                                      "-t" (:threads server) "-p" read-tokens "-n" write-tokens "-r" "1" "-o" "jsonl"))
                   tests (map #(json/parse-string % true) (str/split-lines (str/trim out)))
                   rate (fn [k] (:avg_ts (first (filter #(pos? (k %)) tests))))
                   r {:variant id :round n :read-tps (rate :n_prompt) :write-tps (rate :n_gen)}
                   results (conj results r)]
               (println (format "%-20s %8.0f %8.1f" id (:read-tps r) (:write-tps r)))
               (spit file (with-out-str ((requiring-resolve 'clojure.pprint/pprint)
                                         {:conditions (conditions) :results results})))
               (note-state ids id (str "pauses after round " n))
               (Thread/sleep (* 1000 pause-s))
               results))
           [] (for [n (range 1 (inc rounds)), v vs] [n v]))]
      (fs/delete-if-exists (path "logs/test.edn"))
      (println "\naverage")
      (doseq [id ids :let [rs (filter #(= id (:variant %)) results)
                           mean (fn [k] (/ (reduce + (map k rs)) (count rs)))]]
        (println (format "%-20s %8.0f %8.1f" id (double (mean :read-tps)) (double (mean :write-tps))))))))

(defn missing-parts
  "The parts of the test that have no complete results. Each one has a name and a function."
  [{:keys [id runs image-args coding] :or {runs 1} :as v}]
  (let [results #(when (fs/exists? %) (:results (edn/read-string (slurp %))))
        steps (fn [tasks] (reduce + (map #(or (:runs %) runs) tasks)))]
    (concat
     (when (< (count (results (path "results" (str id ".edn")))) (steps (:tasks config)))
       [["short tasks" #(compare-variant v (:tasks config) "")]])
     (when (and image-args (< (count (results (path "results/images" (str id ".edn")))) (steps (:image-tasks config))))
       [["images" #(compare-variant (update v :args concat image-args) (:image-tasks config) "images")]])
     (when coding
       (for [run (range 1 (inc (:coding-runs config)))
             :let [missing (remove (set (map :task (results (coding-file id run)))) (map :id (:tasks coding/config)))]
             :when (seq missing)]
         [(str "coding run " run) #(code-run v run (set missing))])))))

(defn short-results
  "The results of all short tasks, or else of the sample with one answer for each task."
  [{:keys [id]}]
  (let [n (count (:tasks config))]
    (->> [(path "results" (str id ".edn")) (path "results/sample" (str id ".edn"))]
         (filter fs/exists?)
         (map #(:results (edn/read-string (slurp %))))
         (filter #(= n (count (set (map :task %)))))
         first)))

(defn sample-rank
  "The place of a model in the queue, from its short tasks: fewer failed tasks first, then less time.
  In our results, models with a short time for the short tasks also had short coding tasks."
  [v]
  (let [by-task (vals (group-by :task (short-results v)))]
    [(count (remove #(some :passed %) by-task))
     (reduce + (map (fn [rs] (/ (reduce + (map :total-s rs)) (count rs))) by-task))]))

(defn test-models
  "Run all parts of the test for the given models or variants.
  With more than one model, each model first gets a sample: each short task one time.
  Then the most promising model gets its full test first.
  A model that fails too many tasks in the sample (:skip-failed) gets no full test. Alone, it always gets one.
  A model means its variant with :coding, or else all its variants. Parts with complete results do not run again."
  [ids]
  (let [select (fn [id]
                 (let [vs (filter #(= id (:model-id %)) variants)]
                   ;; A model and a variant can have the same name. Then the name means the model.
                   (or (seq (filter :coding vs)) (seq vs) (seq (filter #(= id (:id %)) variants))
                       (fail (str "unknown model or variant " id)))))
        vs (vec (distinct (mapcat select ids)))
        queue (mapv :id vs)]
    (when (empty? vs) (fail "give one or more models, for example: test inkling"))
    (doseq [{:keys [id model-id]} vs
            :when (not (downloaded? model-id))]
      (fail (str "the files of " id " are missing. Run: bb scripts/evals.clj setup " model-id)))
    (p/process "caffeinate" "-i" "-s" "-w" (str (.pid (java.lang.ProcessHandle/current))))
    (let [failed (atom #{})
          run-parts
          (fn [queue {:keys [id] :as v} parts]
            (doseq [[label run-part] parts]
              (wait-until-ready queue id)
              (note-state queue id (str "runs " label))
              (println (str "\n" (str (java.time.LocalTime/now)) " " id ": " label))
              ;; An error in one part does not stop the other parts and models.
              (try
                (run-part)
                (catch Exception e
                  (println (str "error: " label " of " id " stopped: " (ex-message e)))
                  (swap! failed conj id)))
              (let [pause (:pause-s config)]
                (note-state queue id (format "cools down after %s, continues at %s" label
                                             (subs (str (.plusSeconds (java.time.LocalTime/now) pause)) 0 8)))
                (Thread/sleep (* 1000 pause)))))]
      (doseq [{:keys [id] :as v} vs :when (empty? (missing-parts v))]
        (println (str "\n== " id ": all parts are complete")))
      (when (next vs)
        (doseq [v vs :when (and (seq (missing-parts v)) (not (short-results v)))]
          (run-parts queue v [["sample" #(compare-variant (assoc v :runs 1) (:tasks config) "sample")]])))
      (let [sampled (if (next vs) (sort-by sample-rank (remove #(@failed (:id %)) vs)) vs)
            skip? (fn [v] (and (next vs) (seq (missing-parts v)) (>= (first (sample-rank v)) (:skip-failed config))))
            ranked (vec (remove skip? sampled))]
        (doseq [{:keys [id model-id] :as v} (filter skip? sampled)]
          (println (format "\nskipped: %s failed %d of %d short tasks. To test it anyway: bb scripts/evals.clj test %s"
                           id (first (sample-rank v)) (count (:tasks config)) model-id)))
        (when (next ranked)
          (println "\nThe most promising model first:")
          (doseq [v ranked :let [[failed-tasks seconds] (sample-rank v)]]
            (println (format "  %-22s %d failed tasks, %.1f minutes for the short tasks"
                             (:id v) failed-tasks (/ seconds 60.0)))))
        (doseq [v ranked] (run-parts (mapv :id ranked) v (missing-parts v))))
      (fs/delete-if-exists (path "logs/test.edn"))
      (if (seq @failed)
        (fail (str "not complete: " (str/join " " @failed) ". Run the same command again to continue."))
        (println "\nAll tests are complete. To update the tables: bb scripts/evals.clj report")))))

;; ---- Report

(defn image-result
  "The passed image runs of a variant, or - when it is not tested with images."
  [{:keys [id model-id]}]
  (let [f (path "results/images" (str id ".edn"))]
    (cond
      (not (get-in models [model-id :inputs :image])) "text only"
      (fs/exists? f) (let [rs (:results (edn/read-string (slurp f)))]
                       (str (count (filter :passed rs)) "/" (count rs)))
      :else "-")))

(defn row [{:keys [id hidden-thinking] :as variant}]
  (let [f (path "results" (str id ".edn"))]
    ;; A test that stopped early has no row.
    (when (and (fs/exists? f)
               (= (set (map :id (:tasks config))) (set (map :task (:results (edn/read-string (slurp f)))))))
      (let [{rs :results c :conditions} (edn/read-string (slurp f))
            sum #(reduce + (map % rs))
            runs (/ (count rs) (count (:tasks config)))
            low-power? (or (:low-power-mode c) (get-in c [:start :low-power-mode]) (get-in c [:end :low-power-mode]))
            passes (for [{:keys [id]} (:tasks config)
                         :let [t (filter #(= id (:task %)) rs)]]
                     (str (count (filter :passed t)) "/" (count t)))
            long-log (first (filter #(= "long-log" (:task %)) rs))]
        (format "| %s | %s | %s | %.1f%s | %s | %d | %.1f |"
                id (str/join " | " passes) (image-result variant)
                (/ (sum :tokens) (- (sum :total-s) (if hidden-thinking 0 (sum #(or (:ttft-s %) 0)))))
                (str (when low-power? " (low power)") (when hidden-thinking " (total time)"))
                (if hidden-thinking "-" (format "%.0f" (/ (:prompt-tokens long-log) (:ttft-s long-log))))
                (long (/ (sum :tokens) runs)) (/ (sum :total-s) runs 60.0))))))

(defn put-table
  "Replace the text between the markers of the given name in README.md."
  [marker table]
  (let [[a b] [(str "<!-- " marker ":start -->") (str "<!-- " marker ":end -->")]
        readme (slurp (path "README.md"))
        [i j] [(str/index-of readme a) (str/index-of readme b)]]
    (spit (path "README.md") (str (subs readme 0 (+ i (count a))) "\n" table "\n" (subs readme j)))
    (println table)))

(defn report
  "Write the two results tables into README.md."
  []
  (let [head (str "| Variant | " (str/join " | " (map :id (:tasks config)))
                  " | image | Decode (tokens/s) | Prompt (tokens/s) | Output tokens per run | Minutes per run |")
        line (str "|---|" (str/join (repeat (+ 5 (count (:tasks config))) "---:|")))]
    (put-table "results" (str/join "\n" (concat [head line] (keep row variants))))
    (println)
    (put-table "coding" (coding/table))))

;; ---- Use the model

(defn serve
  "Run one variant in the foreground on the given port, or on the :serve port.
  A purpose, such as coding, selects the recommended variant."
  [[id given-port]]
  (let [{:keys [port variant recommended]} (:serve config)
        port (if given-port (parse-long given-port) port)
        id (get recommended id (or id variant))
        v (first (filter #(= id (:id %)) variants))
        v (when v (-> (assoc v :ctx-size (get-in config [:serve :ctx-size]))
                      (update :args concat (:image-args v))))]
    (when-not v (fail (str "unknown variant " id ". Recommended: " (str/join " " (sort (keys recommended))))))
    (when-not (downloaded? (:model-id v))
      (fail (str "the files of " id " are missing. Run: bb scripts/evals.clj setup " (:model-id v))))
    (println (format "%s: http://127.0.0.1:%d  API: http://127.0.0.1:%d/v1" id port port))
    (let [cmd (server-command v)
          i (.indexOf cmd "--port")]
      (apply p/exec {:dir root} (assoc cmd (inc i) (str port))))))

;; ---- Entry point

(defn odysseus-test
  "Ask one model the research questions in Odysseus: odysseus <model> [question ids]."
  [[id & question-ids]]
  (let [{:keys [model-id request] :as v} (or (first (sort-by #(if (:coding %) 0 1) (filter #(= id (:model-id %)) variants)))
                                             (fail "give a model, for example: odysseus ajax"))
        ;; Odysseus reads the model name: a name with "ajax" gets the prompts and tools that Ajax knows.
        model-name (if (= model-id "ajax") "ajax-9b" model-id)
        flag (fn [k f] (when-let [x (k request)] [f x]))]
    (odysseus/up)
    (odysseus/start-router)
    (with-server (-> v
                     (assoc :alias model-name :ctx-size (get-in config [:odysseus :ctx-size]))
                     (update :args concat (flag :temperature "--temp") (flag :top_p "--top-p")
                             (flag :top_k "--top-k") (flag :min_p "--min-p")
                             (flag :presence_penalty "--presence-penalty")))
      #(odysseus/ask-all (:id v) model-name (:port server) question-ids))))

(def commands
  {"clone-llama" clone-llama
   "build-llama" build-llama "install-litert" install-litert "install-oxil" install-oxil
   "install-odysseus" odysseus/install "stop-odysseus" odysseus/down "regrade-odysseus" odysseus/regrade
   "install-neutrino" install-neutrino "check-sandbox" check-sandbox "report" report "check-coding" coding/check-reference})

(let [[cmd & args] *command-line-args*]
  (cond
    (= cmd "compare") (compare-all args)
    (= cmd "images") (compare-images args)
    (= cmd "setup") (setup args)
    (= cmd "serve") (serve args)
    (= cmd "code") (code args)
    (= cmd "test") (test-models args)
    (= cmd "speed") (speed args)
    (= cmd "odysseus") (odysseus-test args)
    (= cmd "fetch-models") (fetch-models args)
    (commands cmd) ((commands cmd))
    :else (do (println "commands:" (str/join " " (sort (conj (keys commands) "code" "compare" "fetch-models" "images" "odysseus" "serve" "setup" "speed" "test"))))
              (System/exit (if cmd 1 0)))))
