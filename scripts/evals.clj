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
            {:keys [repo revision files]} downloads
            file files]
      (let [gguf (last (str/split-lines
                        (sh-out "uvx" "-q" "--from" "huggingface_hub" "hf" "download"
                                "--quiet" "--revision" revision repo file)))
            link (path "model" file)]
        (fs/create-dirs (fs/parent link))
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

(defn setup-steps
  "The setup steps that a model needs, in sequence."
  [id {:keys [setup variants]}]
  (let [engines (set (map :engine variants))
        own-server? (every? :bin variants)]
    (concat (when (and (:llama engines) (not own-server?))
              [["build llama.cpp" #(do (check-tools ["git" "cmake"]) (clone-llama) (build-llama))]])
            (when (:litert engines) [["install LiteRT-LM" install-litert]])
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
            :llama (concat [(path (or bin (get-in config [:llama :server]))) "--model" model "--alias" "local"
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
  "Run the tasks with one variant and write results/<dir>/<id>.edn."
  [{:keys [id request runs hidden-thinking] :or {runs 1} :as variant} tasks dir]
  (println "\n==" id)
  (check-power)
  (with-server variant
    (fn []
      ;; Keep the Mac awake while this process runs.
      (p/process "caffeinate" "-i" "-w" (str (.pid (java.lang.ProcessHandle/current))))
      (chat (merge request {:messages [{:role "user" :content "Say hi."}] :max_tokens 16}))
      (let [start (conditions)
            results
            (vec (for [{:keys [tools check] :as task} tasks
                       run (range (or (:runs task) runs))]
                   (let [content (message-content task)
                         r (chat (cond-> (merge (update (:request config) :seed + run) request
                                                {:messages [{:role "user" :content content}]})
                                   tools (assoc :tools tools)))
                         r (assoc r :task (:id task) :passed (passed? check r))]
                     (println (format "%-9s %-4s %5d tokens %6.1f tok/s  first token %5.1f s  total %6.1f s"
                                      (:id task) (if (:passed r) "PASS" "FAIL") (or (:tokens r) 0)
                                      (double (or (tokens-per-second hidden-thinking r) 0)) (double (or (:ttft-s r) 0))
                                      (double (:total-s r))))
                     r)))]
        (fs/create-dirs (path "results" dir))
        (spit (path "results" dir (str id ".edn"))
              (with-out-str ((requiring-resolve 'clojure.pprint/pprint)
                             {:variant id :conditions {:start start :end (conditions)} :results results})))))))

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

(defn code
  "Run the coding tasks with a variant: code <variant> [task] [run]. Run 2 and later get their own result files."
  [[id & args]]
  (let [run (or (some parse-long args) 1)
        task-id (first (remove parse-long args))
        suffix (when (> run 1) (str "-run" run))
        v (first (filter #(= id (:id %)) variants))
        v (assoc v :ctx-size (:ctx-size coding/config))]
    (when-not (:id v) (fail (str "unknown variant " id)))
    (when (and task-id (not-any? #(= task-id (:id %)) (:tasks coding/config))) (fail (str "unknown task " task-id)))
    (println "\n==" id "run" run)
    (check-power)
    (with-server v
      (fn []
        (p/process "caffeinate" "-i" "-w" (str (.pid (java.lang.ProcessHandle/current))))
        ;; Save after each task, so that a later error does not lose the finished ones.
        (let [file (path "results/coding" (str id suffix ".edn"))
              start (conditions)
              old (when (and task-id (fs/exists? file)) (:results (edn/read-string (slurp file))))]
          (reduce (fn [results t]
                    (let [r (coding/run-task (:port server) v t suffix)
                          results (conj (vec (remove #(= (:id t) (:task %)) results)) r)]
                      (spit file (with-out-str ((requiring-resolve 'clojure.pprint/pprint)
                                                {:variant id :run run :project (coding/versions)
                                                 :conditions {:start start :end (conditions)} :results results})))
                      results))
                  (vec old)
                  (filter #(or (nil? task-id) (= task-id (:id %))) (:tasks coding/config))))))))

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
    (when (fs/exists? f)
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
    (when-not (every? #(fs/exists? (path "model" %)) (mapcat :files (:downloads (models (:model-id v)))))
      (fail (str "the files of " id " are missing. Run: bb scripts/evals.clj setup " (:model-id v))))
    (println (format "%s: http://127.0.0.1:%d  API: http://127.0.0.1:%d/v1" id port port))
    (let [cmd (server-command v)
          i (.indexOf cmd "--port")]
      (apply p/exec {:dir root} (assoc cmd (inc i) (str port))))))

;; ---- Entry point

(def commands
  {"clone-llama" clone-llama
   "build-llama" build-llama "install-litert" install-litert
   "install-neutrino" install-neutrino "check-sandbox" check-sandbox "report" report "check-coding" coding/check-reference})

(let [[cmd & args] *command-line-args*]
  (cond
    (= cmd "compare") (compare-all args)
    (= cmd "images") (compare-images args)
    (= cmd "setup") (setup args)
    (= cmd "serve") (serve args)
    (= cmd "code") (code args)
    (= cmd "fetch-models") (fetch-models args)
    (commands cmd) ((commands cmd))
    :else (do (println "commands:" (str/join " " (sort (conj (keys commands) "code" "compare" "fetch-models" "images" "serve" "setup"))))
              (System/exit (if cmd 1 0)))))
