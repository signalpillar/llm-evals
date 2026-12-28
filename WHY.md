# Why this setup is a joy to use

Four local model engines, one of them also in a patched version, two sandboxes and a coding agent.
Everything starts with one command, and the main scripts are about 600 lines of Babashka.

This page is a thank-you note to the tools that make that possible.

## Babashka: the star of the show

[Babashka](https://babashka.org) is Clojure for scripts, in one small binary.
It is what shell scripting wants to be when it grows up.

**It starts at once.**
`bb -e '(+ 1 2)'` takes 0.03 seconds on this Mac.
Our whole evaluation script loads in 0.06 seconds.
You get a real language and never wait for it.

**The batteries are included.**
This project talks to HTTP servers, reads streamed answers, parses JSON, starts and stops processes, and walks the file system.
All of that comes with Babashka.
There is no dependency file for the scripts, because there are no dependencies.

**Processes are a pleasure.**
Start a server, wait until it is ready, run the tests, and always stop it, even after an error (a little shortened):

```clojure
(let [proc (apply p/process {:dir root :out (io/file log) :err :out} (server-command variant))]
  (try
    (wait-until-ready proc)
    (f)
    (finally (p/destroy-tree proc))))
```

Try to write that in Bash, with correct quoting and a clean stop.

**Data is just data.**
A model is a small EDN file:

```clojure
{:id "ora-2.5bpw"
 :engine :llama
 :model "model/Muse-Glimmer-1.5-30B-Ora-2.5bpw.gguf"}
```

The settings, the tasks and the results all have this form.
There is no YAML surprise, no string that needs three levels of escapes, and comments are allowed.
To add a model that runs on a known engine, you add a file and no code.

**It stays readable.**
Functions are small, values do not change, and the script reads from top to bottom.
You can come back after a month and still know what it does.

Thank you, [Michiel Borkent](https://github.com/borkdude) and all contributors.
If Babashka saves you an evening too, [support the work](https://github.com/sponsors/borkdude).

## The supporting cast

**[runme](https://runme.dev) makes the README run.**
The documentation and the commands are the same text, so they cannot drift apart.
`runme run setup` runs the cell that you just read.

**[mise](https://mise.jdx.dev) ends "it works on my machine".**
One file pins each tool, and one command installs them, for this folder only.

**[uv](https://docs.astral.sh/uv/) makes Python environments cheap.**
Each engine gets its own, so they never fight.

**The macOS sandbox keeps us calm.**
Fewer than 20 lines of Scheme keep a closed binary away from your files and the internet.
Yes, that is a second Lisp in one project.
We are not sorry.

**Git keeps us honest.**
Small commits show each step, the wrong turns included.
One benchmark told us the opposite of the truth, and the history shows how we found out.

## What we like most

- **You can run it again.** Models, engines and tools have pinned versions.
- **You can check it.** Every answer of every model is in `results/`, the failures too.
- **You can trust the tests.** The hidden coding tests must fail on the old code and pass with a known solution.
- **You can extend it.** One new file, one command, one new row in the table.

Small tools, plain data, and a Lisp that starts before you lift your finger from the key.
That is a good way to spend an evening with your laptop.
