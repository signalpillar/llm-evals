;; Research test: a local model answers web questions in the app Odysseus.
;; Odysseus runs in containers, because its agent has tools for files and a shell.
;; scripts/evals.clj starts the model server and calls ask-all. Questions are in odysseus/questions.edn.
(ns odysseus
  (:require [babashka.fs :as fs]
            [babashka.http-client :as http]
            [babashka.process :as p]
            [cheshire.core :as json]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(def root (str (fs/parent (fs/parent (fs/absolutize *file*)))))
(defn path [& parts] (str (apply fs/path root parts)))
(def config (:odysseus (edn/read-string (slurp (path "config.edn")))))
(def questions (edn/read-string (slurp (path "odysseus/questions.edn"))))
(def source (path "engines/odysseus"))
(def home (path "engines/odysseus-home"))
(def app (str "http://127.0.0.1:" (:port config)))

(defn compose [& args]
  (apply p/shell {:dir source
                  :extra-env {"ODYSSEUS_IMAGE" (:image config)
                              "APP_PORT" (str (:port config))
                              "APP_DATA_DIR" (str home "/data") "APP_LOGS_DIR" (str home "/logs")
                              "APP_COOKBOOK_DIR" (str home "/cookbook")
                              "SEARXNG_HOST_PORT" (str (:search-port config))
                              "ODYSSEUS_SPEC_ROUTER_URL" (str "http://host.docker.internal:" (:router-port config))}}
         "docker" "compose" "-p" "llm-evals-odysseus" args))

(defn install-router
  "Install the router with the script of Odysseus, in engines/odysseus-home."
  []
  (let [adapters (str home "/adapters") {:keys [repo files]} (:router config)]
    (apply p/shell "uvx" "--from" "huggingface_hub" "hf" "download" repo "--local-dir" adapters
           (mapcat #(vector "--include" %) files))
    ;; The router reads every folder here as a model.
    (fs/delete-tree (str adapters "/.cache"))
    (let [out (:out (p/shell {:out :string :dir source} "python3" "-c"
                             (str "import sys; sys.path.insert(0, 'scripts'); import ajax_router_server as r\n"
                                  "from pathlib import Path\n"
                                  "code, base = r.install(Path(sys.argv[1])); print('RESULT', code, base)")
                             (str home "/router")))
          [_ code base] (str/split (last (filter #(str/starts-with? % "RESULT") (str/split-lines out))) #" ")]
      (spit (str home "/router.edn") (pr-str {:code code :base base :adapters adapters})))))

(defn install
  "Get the source with the container settings, the images and the router. Docker must run."
  []
  (when-not (fs/exists? source)
    (p/shell "git" "clone" "-q" "--depth" "1" "-b" (:tag config) "https://github.com/odysseus-dev/odysseus.git" source))
  (when-not (fs/exists? (path "engines/odysseus/.env"))
    (fs/copy (path "engines/odysseus/.env.example") (path "engines/odysseus/.env")))
  (doseq [d ["data" "logs" "cookbook"]] (fs/create-dirs (str home "/" d)))
  (compose "pull" "--quiet" "odysseus" "searxng" "chromadb")
  (when-not (fs/exists? (str home "/router.edn")) (install-router)))

(defn router-ready? []
  (some? (try (http/get (format "http://127.0.0.1:%d/" (:router-port config)) {:throw false}) (catch Exception _ nil))))

(defn start-router
  "Start the router in a sandbox without internet. It stops together with this script."
  []
  (when-not (router-ready?)
    (let [{:keys [code base adapters]} (edn/read-string (slurp (str home "/router.edn")))
          param (fn [k v] ["-D" (str k "=" v)])]
      (apply p/process {:dir code :out (io/file (path "logs/odysseus-router.log")) :err :out :shutdown p/destroy-tree}
             (concat ["/usr/bin/env" "-i" "PATH=/usr/bin:/bin:/usr/sbin:/sbin" (str "HOME=" home)
                      "HF_HUB_OFFLINE=1" "JEFF_BACKEND=mlx" "JEFF_QUEUE_MS=3000" "JEFF_HOST=127.0.0.1"
                      (str "JEFF_CHECKPOINT=" base) (str "JEFF_ADAPTERS=" adapters) (str "PORT=" (:router-port config))
                      "/usr/bin/sandbox-exec"]
                     (param "HOME" home)
                     ;; uv keeps its Python outside of the project.
                     (param "BIN" (str (fs/path (fs/home) ".local/share")))
                     (param "MODEL" home) (param "HUB" home)
                     ["-f" (path "engines/oxil.sb") (str code "/.venv/bin/jeff-serve")]))
      (loop [n 120]
        (cond
          (router-ready?) :ready
          (zero? n) (throw (ex-info "the router is not ready, see logs/odysseus-router.log" {}))
          :else (do (Thread/sleep 1000) (recur (dec n))))))))

(defn up []
  (compose "up" "-d" "--no-build" "odysseus")
  (loop [n 180]
    (cond
      (= 200 (:status (try (http/get (str app "/api/auth/status") {:throw false}) (catch Exception _ nil)))) :ready
      (zero? n) (throw (ex-info "Odysseus is not ready after 3 minutes" {}))
      :else (do (Thread/sleep 1000) (recur (dec n))))))

(defn down [] (compose "down"))

(defn login
  "The session cookie of a local test account. Its random password stays in engines/odysseus-home."
  []
  (let [f (str home "/login.edn")
        account (if (fs/exists? f)
                  (edn/read-string (slurp f))
                  {:username "evals" :password (str (random-uuid))})
        post (fn [route] (http/post (str app "/api/auth/" route)
                                    {:headers {"Content-Type" "application/json"}
                                     :body (json/generate-string account) :throw false}))]
    (when-not (fs/exists? f)
      (let [r (post "setup")]
        (when-not (= 200 (:status r)) (throw (ex-info (str "account: " (:body r)) {})))
        (spit f (pr-str account))))
    (let [r (post "login") c (get-in r [:headers "set-cookie"])]
      (when-not (= 200 (:status r)) (throw (ex-info (str "login: " (:body r)) {})))
      (str/join "; " (map #(first (str/split % #";")) (if (string? c) [c] c))))))

(defn post-form [cookie route form & [opts]]
  (let [r (http/post (str app route) (merge {:headers {"Cookie" cookie} :form-params form :throw false} opts))]
    (when-not (<= 200 (:status r) 299)
      (throw (ex-info (str route ": " (:status r) " " (if (string? (:body r)) (:body r) (slurp (:body r)))) {})))
    r))

(defn add-model
  "Tell Odysseus where the model server on this Mac is."
  [cookie model-name port]
  (-> (post-form cookie "/api/model-endpoints"
                 {"name" model-name "base_url" (format "http://host.docker.internal:%d/v1" port)
                  "supports_tools" "true" "pinned_models" model-name})
      :body (json/parse-string true)))

(defn events
  "The events of an answer stream, until its end or the time limit."
  [stream deadline]
  (with-open [r (io/reader stream)]
    (loop [acc []]
      (let [line (.readLine r)]
        (cond
          (or (nil? line) (= line "data: [DONE]")) {:events acc}
          (> (System/currentTimeMillis) deadline) {:events acc :timeout true}
          (str/starts-with? line "data:") (recur (conj acc (try (json/parse-string (subs line 5) true) (catch Exception _ {}))))
          :else (recur acc))))))

(defn answer-text
  "The visible answer. A final_response event replaces the text before it."
  [evs]
  (str/trim (reduce (fn [text e]
                      (cond (= "final_response" (:type e)) (str (:content e))
                            (and (string? (:delta e)) (not (:thinking e))) (str text (:delta e))
                            :else text))
                    "" evs)))

(defn ask [cookie {endpoint-id :id url :base_url} model-name {:keys [id question expect]}]
  (let [session (-> (post-form cookie "/api/session" {"name" id "endpoint_url" (str url) "endpoint_id" (str endpoint-id)
                                                      "model" model-name "skip_validation" "true" "rag" "false"})
                    :body (json/parse-string true) :id)
        start (System/currentTimeMillis)
        limit-ms (* 60000 (:timeout-min config))
        {evs :events :keys [timeout]}
        (events (:body (post-form cookie "/api/chat_stream"
                                  {"message" question "session" session "mode" "agent" "agent_prompt_mode" "auto"
                                   "selected_endpoint_id" (str endpoint-id) "selected_model" model-name
                                   "allow_web_search" "true"}
                                  {:as :stream :timeout limit-ms}))
                (+ start limit-ms))
        text (answer-text evs)]
    ;; The agent can search earlier chats, where it can find the answers of other models.
    (http/post (str app "/api/session/" session "/delete") {:headers {"Cookie" cookie} :throw false})
    {:question id
     :passed (boolean (and (not timeout) (every? #(re-find (re-pattern %) text) expect)))
     :minutes (/ (- (System/currentTimeMillis) start) 60000.0)
     :timeout (boolean timeout)
     :tools (mapv #(select-keys % [:tool :command]) (filter #(= "tool_start" (:type %)) evs))
     :errors (mapv #(or (:error %) (:message %) (:content %)) (filter #(= "error" (:type %)) evs))
     :answer text}))

(defn regrade
  "Check the saved answers again, after a change of the :expect patterns."
  []
  (let [expect (into {} (map (juxt :id :expect) questions))]
    (doseq [f (sort (map str (fs/glob (path "results/odysseus") "*.edn")))]
      (let [data (edn/read-string (slurp f))
            data (update data :results
                         (partial mapv (fn [r]
                                         (let [passed (boolean (and (not (:timeout r)) (not (:wrong r))
                                                                    (every? #(re-find (re-pattern %) (:answer r)) (expect (:question r)))))]
                                           (when (not= passed (:passed r)) (println (:variant data) (:question r) (:run r) (:passed r) "->" passed))
                                           (assoc r :passed passed)))))]
        (spit f (with-out-str (clojure.pprint/pprint data)))))))

(defn ask-all
  "Ask the model that runs on the given port all questions, or only those with the given ids.
  Each call adds one run to the results of the model."
  [variant-id model-name port ids]
  (let [cookie (login)
        endpoint (add-model cookie model-name port)
        out (path "results/odysseus" (str variant-id ".edn"))
        old (if (fs/exists? out) (:results (edn/read-string (slurp out))) [])
        run (inc (reduce max 0 (map :run old)))]
    (fs/create-dirs (fs/parent out))
    (println (str "\n== " variant-id " in Odysseus " (:tag config) ", run " run))
    (reduce
     (fn [rs q]
       (let [{:keys [question passed minutes tools] :as r} (assoc (ask cookie endpoint model-name q) :run run)
             rs (conj rs r)]
         (println (format "%-18s %s  %4.1f min  %2d tool calls" question (if passed "PASS" "FAIL") minutes (count tools)))
         (spit out (with-out-str (clojure.pprint/pprint {:variant variant-id :odysseus (:tag config) :results rs})))
         rs))
     old (if (seq ids) (filter #((set ids) (:id %)) questions) questions))))
