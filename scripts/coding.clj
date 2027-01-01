;; Coding test: an agent (pi) and a local model work on tasks in a copy of a real project.
;; Tasks are in coding/tasks.edn. scripts/evals.clj starts the model server and calls run-task.
(ns coding
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [cheshire.core :as json]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(def root (str (fs/parent (fs/parent (fs/absolutize *file*)))))
(defn path [& parts] (str (apply fs/path root parts)))
(def config (edn/read-string (slurp (path "coding/tasks.edn"))))

(defn out [dir & cmd] (:out (apply p/shell {:dir dir :out :string} cmd)))

(defn versions
  "What a result depends on: the project commit, the tasks with their hidden tests, and the agent."
  []
  (let [files (cons (path "coding/tasks.edn") (sort (map str (fs/glob (path "coding/hidden") "*.py"))))
        digest (.digest (java.security.MessageDigest/getInstance "SHA-256") (.getBytes (str/join (map slurp files)) "UTF-8"))]
    {:repo (:repo config) :commit (:commit config)
     :tasks-sha256 (subs (format "%064x" (BigInteger. 1 digest)) 0 16)
     :pi (str/trim (out root "pi" "--version"))}))

(defn source
  "A local copy of the project. Only the first run needs the network."
  []
  (let [dir (path "coding/work/source.git")
        has-commit? #(and (fs/exists? dir)
                          (zero? (:exit (p/shell {:dir dir :continue true :out :string :err :string}
                                                 "git" "cat-file" "-e" (str (:commit config) "^{commit}")))))]
    (when-not (has-commit?)
      (when (fs/exists? dir) (fs/delete-tree dir {:force true}))
      (p/shell "git" "clone" "-q" "--bare" (:repo config) dir))
    dir))

(defn prepare
  "A new clone of the project at the pinned commit, with its own Python environment."
  [work]
  (when (fs/exists? work) (fs/delete-tree work {:force true}))
  (fs/create-dirs (fs/path work "home"))
  (let [repo (str (fs/path work "repo"))]
    (p/shell "git" "clone" "-q" (source) repo)
    (p/shell {:dir repo} "git" "checkout" "-q" "-B" "work" (:commit config))
    (p/shell {:dir repo} "git" "remote" "remove" "origin")
    (p/shell {:dir repo} "uv" "venv" "-q" "--python" "3.13" ".venv")
    (p/shell {:dir repo} "uv" "pip" "install" "-q" "--python" ".venv/bin/python" "-e" ".")
    repo))

(defn pi-packages
  "The node_modules folder that contains the agent pi."
  []
  (let [real (str (fs/real-path (fs/which "pi")))]
    (subs real 0 (+ (str/index-of real "/node_modules") (count "/node_modules")))))

(defn sandbox
  "Command prefix: the agent sandbox with an empty environment."
  [work port env]
  (let [node (fs/parent (fs/parent (fs/real-path (fs/which "node"))))
        python (fs/parent (fs/parent (fs/real-path (fs/path work "repo/.venv/bin/python"))))]
    (concat ["/usr/bin/env" "-i" (str "PATH=" node "/bin:/opt/homebrew/bin:/usr/bin:/bin") (str "HOME=" work "/home")
             "LANG=en_US.UTF-8" "GIT_AUTHOR_NAME=agent" "GIT_AUTHOR_EMAIL=agent@localhost"
             "GIT_COMMITTER_NAME=agent" "GIT_COMMITTER_EMAIL=agent@localhost"]
            (for [[k v] env] (str k "=" v))
            ["/usr/bin/sandbox-exec" "-D" (str "WORK=" work) "-D" (str "NODE=" node) "-D" (str "PYTHON=" python) "-D" (str "PI=" (pi-packages))
             "-D" (str "SERVER=localhost:" port) "-f" (path "engines/agent.sb")])))

(defn write-agent-config
  "Settings for pi that know only the local model. The user's own pi settings are not used."
  [work port {:keys [request coding]}]
  (let [dir (fs/path work "home/agent")]
    (fs/create-dirs dir)
    (spit (str (fs/path dir "models.json"))
          (json/generate-string
           {:providers
            {:local {:baseUrl (str "http://127.0.0.1:" port "/v1") :api "openai-completions" :apiKey "local"
                     :compat {:supportsDeveloperRole false :supportsReasoningEffort true :maxTokensField "max_tokens"}
                     :models [{:id (:model request "local") :reasoning true
                               :contextWindow (:ctx-size config) :maxTokens 8192
                               :samplingParams (dissoc request :model :reasoning_effort)}]}}}))
    (str dir)))

(defn metrics [events]
  (let [events (keep #(try (json/parse-string % true) (catch Exception _ nil)) (str/split-lines (slurp events)))
        replies (for [{:keys [type message]} events :when (and (= type "message_end") (= "assistant" (:role message)))] message)]
    {:turns (count replies)
     :output-tokens (reduce + (keep #(get-in % [:usage :output]) replies))
     :max-context (reduce max 0 (keep #(get-in % [:usage :totalTokens]) replies))
     :tool-calls (count (filter #(= "tool_execution_end" (:type %)) events))
     :tool-errors (count (filter #(and (= "tool_execution_end" (:type %)) (:isError %)) events))
     :last-stop (:stopReason (last replies))
     :error (:errorMessage (last replies))}))

(defn unittest
  "Run tests in the sandbox. An endless loop in the model's code can fill the memory, so stop after 60 seconds."
  [work port dir & args]
  (let [proc (apply p/process {:dir dir :out :string :err :out}
                    (concat (sandbox work port {"PYTHONPATH" "src:tests" "PYTHONDONTWRITEBYTECODE" "1"})
                            [(str work "/repo/.venv/bin/python") "-m" "unittest"] args))
        r (or (deref proc 60000 nil) (do (p/destroy-tree proc) (assoc @proc :stopped true)))
        ;; Results are public, so they do not show where the project is on this Mac.
        output (-> (:out r) (str/replace (str root "/") "") (str/replace (System/getProperty "user.home") "~"))]
    {:passed (and (not (:stopped r)) (zero? (:exit r)))
     :summary (if (re-find #"(?m)^Ran \d+ test" output) (last (str/split-lines (str/trim output))) "stopped before the end")
     :output output}))

(defn check
  "Run the hidden tests and the original tests against the agent's code. Its changes to tests/ do not count here."
  [work port id]
  (let [dir (str (fs/path work "check"))
        repo (str (fs/path work "repo"))
        hidden (str "test_hidden_" (str/replace id "-" "_"))]
    (when (fs/exists? dir) (fs/delete-tree dir {:force true}))
    (fs/create-dirs dir)
    (doseq [f (fs/list-dir repo) :when (not (#{".git" ".venv" "tests"} (fs/file-name f)))]
      (if (fs/directory? f) (fs/copy-tree f (fs/path dir (fs/file-name f))) (fs/copy f dir)))
    (fs/create-dirs (fs/path dir "tests"))
    (doseq [f (str/split-lines (out repo "git" "ls-tree" "--name-only" (:commit config) "tests/"))]
      (spit (str (fs/path dir f)) (out repo "git" "show" (str (:commit config) ":" f))))
    (fs/copy (path "coding/hidden" (str hidden ".py")) (fs/path dir "tests"))
    {:hidden (unittest work port dir "-v" hidden)
     :original (unittest work port dir "test_lint" "test_score" "test_extracted")
     :own (unittest work port repo "discover" "-s" "tests")}))

(defn run-task [port {:keys [id coding request] :as variant} task suffix]
  (let [work (path "coding/work" (str id "-" (:id task) suffix))
        repo (prepare work)
        agent-dir (write-agent-config work port variant)
        events (str (fs/path work "events.jsonl"))
        start (System/nanoTime)
        proc (apply p/process {:dir repo :out (io/file events) :err (io/file (str work "/agent.log")) :in "" :shutdown p/destroy-tree}
                    (concat (sandbox work port {"PI_CODING_AGENT_DIR" agent-dir "PI_OFFLINE" "1"})
                            [(str (fs/real-path (fs/which "pi")))
                             "--provider" "local" "--model" (:model request "local")
                             "--thinking" (:thinking coding "medium") "--mode" "json" "--no-session"
                             "--no-extensions" "--no-mcp" "--no-skills" "--offline" "--no-approve"
                             "--tools" "read,bash,edit,write" (:prompt task)]))
        done (deref proc (* 60000 (:timeout-min config)) nil)
        _ (when-not done (p/destroy-tree proc) (deref proc 10000 nil))
        minutes (/ (- (System/nanoTime) start) 6e10)]
    ;; Without a reply from the model there is no result to record.
    (when (zero? (:turns (metrics events)))
      (println (str "error: the agent got no reply from the model. Its log " work "/agent.log starts with:\n"
                    (str/join "\n" (take 8 (str/split-lines (slurp (str work "/agent.log")))))))
      (throw (ex-info "no agent run" {})))
    (p/shell {:dir repo} "git" "add" "-A")
    (fs/create-dirs (path "results/coding"))
    (spit (path "results/coding" (str id "-" (:id task) suffix ".patch")) (out repo "git" "diff" "--cached" (:commit config)))
    (let [r (merge {:task (:id task) :minutes minutes :timeout (nil? done) :exit (:exit done)}
                   (metrics events) (check work port (:id task)))]
      (println (format "%-12s %-4s  hidden %-28s original %-4s own %-4s  %5.1f min  %d turns  %d tokens%s"
                       (:id task) (if (and (-> r :hidden :passed) (-> r :original :passed)) "PASS" "FAIL")
                       (-> r :hidden :summary) (if (-> r :original :passed) "ok" "FAIL") (if (-> r :own :passed) "ok" "FAIL")
                       minutes (:turns r) (:output-tokens r) (if (:timeout r) "  TIMEOUT" "")))
      r)))

(defn check-reference
  "Prove that the hidden tests fail on the original code and pass with the reference solution."
  []
  (let [work (path "coding/work/reference")
        repo (prepare work)
        result (fn [] (mapv #(-> (check work 1 (:id %)) :hidden :passed) (:tasks config)))
        before (result)]
    (p/shell {:dir repo} "git" "apply" (path "coding/reference.patch"))
    (let [after (result)]
      (println "original code: " before "\nreference:     " after)
      (when-not (and (every? false? before) (every? true? after)) (System/exit 1)))))

(defn solved? [{:keys [hidden original]}] (boolean (and (:passed hidden) (:passed original))))

(defn hidden-count [{:keys [output summary]}]
  (if-let [[_ n] (re-find #"Ran (\d+) test" output)]
    (let [bad (reduce + (map (comp parse-long second) (re-seq #"(?:failures|errors)=(\d+)" summary)))]
      (str (max 0 (- (parse-long n) bad)) "/" n))
    "stopped"))

(defn table
  "A summary of all runs for each variant, then each run."
  []
  (let [rows (for [f (fs/glob (path "results/coding") "*.edn")
                   :let [{:keys [variant run results]} (edn/read-string (slurp (str f)))]
                   r results]
               (assoc r :variant variant :run (or run 1)))
        task-ids (map :id (:tasks config))
        ratio (fn [rs] (if (seq rs) (str (count (filter solved? rs)) "/" (count rs)) "-"))
        useful (:useful-min (edn/read-string (slurp (path "config.edn"))))
        limit (:timeout-min config)
        ;; Older runs had a limit of 40 minutes. An attempt that the limit stopped has a few seconds more.
        within (fn [rs minutes] (str (count (filter #(and (solved? %) (<= (:minutes %) (+ minutes 0.3))) rs)) "/" (count rs)))]
    (str/join
     "\n"
     (concat
      [(str "| Variant | " (str/join " | " task-ids) " | In " useful " minutes | In " limit " minutes | Solved at all | Average minutes |")
       (str "|---|" (str/join (repeat (+ 4 (count task-ids)) "---:|")))]
      (for [[variant rs] (sort-by key (group-by :variant rows))]
        (format "| %s | %s | **%s** | %s | %s | %.1f |" variant
                (str/join " | " (for [t task-ids] (ratio (filter #(= t (:task %)) rs))))
                (within rs useful) (within rs limit) (ratio rs) (/ (reduce + (map :minutes rs)) (count rs))))
      ["" "<details>" "<summary><b>Each run</b></summary>" "" "| Variant | Task | Run | Result | Hidden tests | Minutes | Turns | Tool errors | Output tokens |"
       "|---|---|---:|---|---|---:|---:|---:|---:|"]
      (for [{:keys [variant task run hidden minutes turns tool-errors output-tokens timeout] :as r}
            (sort-by (juxt :variant #(.indexOf (vec task-ids) (:task %)) :run) rows)]
        (format "| %s | %s | %d | %s%s | %s | %.1f | %d | %d | %d |" variant task run
                (if (solved? r) "pass" "FAIL") (if timeout " (time limit)" "")
                (hidden-count hidden) minutes turns tool-errors output-tokens))
      ["" "</details>"]))))
