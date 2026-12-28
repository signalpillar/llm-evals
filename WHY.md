# Why this setup is a joy to use

Four local model engines, one of them also in a patched version, two sandboxes and a coding agent.
Everything starts with one command, and the main scripts are about 600 lines of Babashka.

This page is a thank-you note to the tools that make that possible.

```mermaid
flowchart TD
    MI["🧰 mise<br/>installs the tools"] --> RU["📖 runme<br/>runs the README"]
    RU --> BB["⭐ Babashka<br/>does the work"]
    BB --> UV["🐍 uv<br/>Python for the engines"]
    BB --> SB["🛡️ macOS sandbox<br/>keeps programs in their place"]
    BB --> LL["🧠 Local models"]
    BB --> ED["📄 EDN files<br/>settings and results"]
    ED --> GI["🌳 Git<br/>remembers each step"]
```

## Babashka: the star of the show

[Babashka](https://babashka.org) is Clojure for scripts, in one small binary.

> It is what shell scripting wants to be when it grows up.

| We need | In a Bash script | In Babashka |
|---|---|---|
| Call an HTTP server | `curl` and flags | `babashka.http-client`, built in |
| Read JSON | install `jq`, learn its language | `cheshire`, built in |
| Stop a server after an error | `trap`, and hope | `try` and `finally` |
| Settings | text with quotes in quotes | EDN: plain data |
| A list of maps | please do not | `[{:id "a"} {:id "b"}]` |
| Start time | fast | **0.03 seconds** |


### ⚡ It starts at once

`bb -e '(+ 1 2)'` takes 0.03 seconds on this Mac.
Our whole evaluation script loads in 0.06 seconds.
You get a real language and never wait for it.

### 🔋 The batteries are included

This project talks to HTTP servers, reads streamed answers, parses JSON, starts and stops processes, and walks the file system.
All of that comes with Babashka.
There is no dependency file for the scripts, because there are no dependencies.

### 🧵 Processes are a pleasure

Start a server, wait until it is ready, run the tests, and always stop it, even after an error (a little shortened):

```clojure
(let [proc (apply p/process {:dir root :out (io/file log) :err :out} (server-command variant))]
  (try
    (wait-until-ready proc)
    (f)
    (finally (p/destroy-tree proc))))
```

Try to write that in Bash, with correct quoting and a clean stop.

### 📄 Data is just data

A model is a small EDN file:

```clojure
{:id "ora-2.5bpw"
 :engine :llama
 :model "model/Muse-Glimmer-1.5-30B-Ora-2.5bpw.gguf"}
```

The settings, the tasks and the results all have this form.
There is no YAML surprise, no string that needs three levels of escapes, and comments are allowed.
To add a model that runs on a known engine, you add a file and no code.

### 👓 It stays readable

Functions are small, values do not change, and the script reads from top to bottom.
You can come back after a month and still know what it does.

> [!TIP]
> Thank you, [Michiel Borkent](https://github.com/borkdude) and all contributors.
> If Babashka saves you an evening too, [support the work](https://github.com/sponsors/borkdude).

## The supporting cast

| Tool | What it does here | Why we like it |
|---|---|---|
| 📖 [runme](https://runme.dev) | Runs the code cells of the README | The documentation and the commands are the same text, so they cannot drift apart. |
| 🧰 [mise](https://mise.jdx.dev) | Installs the tools in `mise.toml` | It ends "it works on my machine", and only for this folder. |
| 🐍 [uv](https://docs.astral.sh/uv/) | Makes a Python environment for each engine | They never fight. |
| 🛡️ macOS sandbox | Keeps a closed binary away from your files and the internet | It needs fewer than 20 lines of Scheme. |
| 🌳 Git | Shows each step, the wrong turns included | One benchmark told us the opposite of the truth, and the history shows how we found out. |

> Yes, the sandbox rules are a second Lisp in one project.
> We are not sorry.

## What we like most

- 🔁 **You can run it again.** Models, engines and tools have pinned versions.
- 🔍 **You can check it.** Every answer of every model is in `results/`, the failures too.
- 🧪 **You can trust the tests.** The hidden coding tests must fail on the old code and pass with a known solution.
- 🧱 **You can extend it.** One new file, one command, one new row in the table.

Small tools, plain data, and a Lisp that starts before you lift your finger from the key.
That is a good way to spend an evening with your laptop.
