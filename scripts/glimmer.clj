#!/usr/bin/env bb
;; Run Muse Glimmer 1.5 locally and compare it with Loyal 6GB.
;; Usage: bb scripts/glimmer.clj <command>
;; Settings are in config.edn.
(ns glimmer
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [clojure.edn :as edn]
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
  (let [{:keys [repo revision files]} (:model config)]
    (fs/create-dirs (path "model"))
    (doseq [file (vals files)]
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

;; ---- Entry point

(def commands
  {"check-tools" check-tools "fetch-models" fetch-models "clone-llama" clone-llama
   "build-llama" build-llama "setup" setup})

(let [[cmd] *command-line-args*]
  (if-let [f (commands cmd)]
    (f)
    (do (println "commands:" (str/join " " (sort (keys commands))))
        (System/exit (if cmd 1 0)))))
