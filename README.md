---
shell: bash
---

# Local LLM evaluations

This project runs local models on one Mac with the same tasks and the same measurements.
The question for each model is whether it is useful on a base M5 with 34 GB RAM.

## Results

Conclusions on 28 December 2026:

- **Neutrino-2 is the best result:** it passed all tasks in all runs, in 0.9 minutes per run.
  Its runtime is closed, so it runs in a sandbox.
- **Ora 2.5-bit Glimmer is the best result with an open runtime:** it also passed all tasks, in 7.5 minutes per run.
- **Gemma 4 E4B on the Neural Engine reads long text fastest of the models that passed long-log each time.**
  It failed code.
- Four tasks are a small test.
  They show if a model is usable, not which model is better at difficult work.

This cell writes the table below from the files in `results/`.

```sh {"name":"report"}
bb scripts/evals.clj report
```

<!-- results:start -->
| Variant | logic | code | long-log | tool | Decode (tokens/s) | Prompt (tokens/s) | Output tokens per run | Minutes per run |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| gemma4-e4b-ane-think | 1/1 | 0/1 | 1/1 | 1/1 | 22.3 (total time) | - | 6307 | 4.7 |
| gemma4-e4b-ane | 1/1 | 0/1 | 1/1 | 1/1 | 45.9 | 1373 | 2143 | 0.9 |
| glimmer-llamacpp | 1/1 | 1/1 | 1/1 | 1/1 | 4.9 | 73 | 4860 | 17.9 |
| glimmer-llamacpp-draft | 3/3 | 3/3 | 3/3 | 3/3 | 10.1 | 94 | 4795 | 8.3 |
| glimmer-oxinfer | 1/1 | 1/1 | 1/1 | 1/1 | 5.0 | 93 | 5219 | 18.5 |
| glimmer-oxinfer-draft | 1/1 | 1/1 | 1/1 | 1/1 | 7.3 | 84 | 5388 | 13.3 |
| ora-3.1bpw-draft | 3/3 | 3/3 | 2/3 | 3/3 | 11.6 | 89 | 5884 | 8.9 |
| ora-2.5bpw-draft | 3/3 | 3/3 | 3/3 | 3/3 | 10.4 | 94 | 4435 | 7.5 |
| ora-3.1bpw | 1/1 | 1/1 | 0/1 | 1/1 | 5.5 | 80 | 8792 | 28.1 |
| ora-2.5bpw | 1/1 | 1/1 | 1/1 | 1/1 | 5.9 | 79 | 4665 | 14.3 |
| loyal-llamacpp | 1/1 | 0/1 | 1/1 | 1/1 | 9.2 | 100 | 7451 | 14.6 |
| minico-llamacpp-medium | 3/3 | 0/3 | 1/3 | 3/3 | 48.8 | 1234 | 14108 | 4.8 |
| minico-llamacpp-low | 3/3 | 0/3 | 0/3 | 3/3 | 49.8 | 1603 | 10183 | 3.4 |
| minico-llamacpp-medium-16k | 3/3 | 0/3 | 2/3 | 3/3 | 49.5 | 1759 | 25850 | 8.7 |
| neutrino2-draft | 3/3 | 3/3 | 3/3 | 3/3 | 57.9 | 355 | 2149 | 0.9 |
| neutrino2 | 1/1 | 1/1 | 1/1 | 1/1 | 34.7 | 329 | 2053 | 1.2 |
<!-- results:end -->

- Each task column shows the passed runs. The second number is the number of runs.
- `Prompt` is the speed for the first long-log request, which has 4,600 to 5,900 tokens.
- `(low power)` marks a run in Low Power Mode. Its speed is not valid.
- `(total time)` marks a server that hides the thinking text.
  Its speed includes the time to process the prompt, so the real decode speed is higher.
- Other apps were open during all runs, so the Mac can be faster than these numbers.

## Use a recommended model

Each cell starts one model on http://127.0.0.1:8090/v1 with an OpenAI-compatible API.
Run one model at a time.
To stop it, press Ctrl-C.
Complete [Setup](#setup) first.

| Use | Model | Model name in the request |
|---|---|---|
| Daily use | Neutrino-2 with draft | `neutrino-2` |
| Daily use with an open runtime | Glimmer, Ora 2.5-bit with draft | `local` |
| Quick questions about long text | Gemma 4 E4B on the Neural Engine | `model/gemma-4-E4B-it_coreai_8k_vision.litertlm` |

**Daily use.**
Neutrino-2 passed all tasks and is the fastest.
Its runtime is closed, so this cell always starts it in the sandbox.

```sh {"name":"serve"}
bb scripts/evals.clj serve neutrino2-draft
```

**Daily use with an open runtime.**
It also passed all tasks, but it is more than 5 times slower.

```sh {"name":"serve-glimmer"}
bb scripts/evals.clj serve ora-2.5bpw-draft
```

**Quick questions about long text.**
It leaves the GPU free.
Its context is 8,192 tokens, and it failed the code task.
It loads the model at the first request.

```sh {"name":"serve-gemma"}
bb scripts/evals.clj serve gemma4-e4b-ane
```

The context is 32,768 tokens (`:serve` in `config.edn`), except for Gemma, where the file fixes 8,192.
To use another port, add it: `bb scripts/evals.clj serve neutrino2-draft 8091`.
To start another variant, use its name from the results table.

### What "draft" means

A variant with `draft` in its name uses a second, small model.
The small model guesses the next few tokens, and the large model checks all of them in one step.
Correct guesses save time, and the large model replaces wrong ones.
This method is speculative decoding.
It changes the speed, not the quality, and it needs some more memory.

## What we learned

**About speed**

- File size does not tell the speed.
  The number of weights that are active for each token is more important.
  Glimmer has 27.9 billion weights, and Neutrino-2 has 26.4 billion.
  Neutrino-2 is more than 5 times faster here.
  Its base model, Inkling-2-Mini, uses only about 3.4 billion weights for each token.
- A draft model made decoding about 1.5 to 1.8 times faster in these tests.
- Tokens per second is not the time to an answer.
  A model that thinks less can finish earlier at the same speed.
- Agents and long documents need fast prompt processing.
  Here the speeds go from 73 to more than 1,300 tokens/s.

**About measurement**

- Low Power Mode made Minico about two times slower.
  The script refuses to measure in this mode.
- The Mac gets slower during long runs.
  One benchmark gave the opposite order of three models when it had no pauses.
- The same seed gives the same text.
  Two runs with one seed are one sample.
- Draft models are very fast on text that repeats.
  A model in a loop gets a high speed and a wrong answer.
- Some servers do not send the thinking text.
  Then the client can measure only the total time.
- Read the answers that fail.
  Some failures are a wrong answer, and others are only a token limit.

## Next candidates

These models are not tested here yet.
The numbers are from their makers.

| Model | Size | Why |
|---|---:|---|
| [Inkling-2-Mini GSQ-RCO](https://huggingface.co/ISTA-DASLab/Inkling-2-Mini-GSQ-RCO-GGUF), IQ3_S | 10.6 GiB | The base model of Neutrino-2, for llama.cpp. It keeps 99.2% of the original score. |
| [Inkling-2-Mini GSQ-RCO](https://huggingface.co/ISTA-DASLab/Inkling-2-Mini-GSQ-RCO-GGUF), Q2_K_XL | 9.1 GiB | A smaller file that keeps 98.0%. |
| [Caveling-2-Mini GSQ-RCO](https://huggingface.co/caveman-so/caveling-2-mini-GSQ-RCO-GGUF), IQ3_S | 10.8 GiB | Inkling-2-Mini, changed to think less. |

They have the Apache 2.0 license and a small draft model.
They show if Neutrino-2 is fast because of its closed runtime or because of its model.

## Prerequisites

- macOS on Apple Silicon, 32 GB RAM or more, and 40 GB of free disk space.
- `git`, `cmake`, `python3` and the Xcode command line tools.
- `uv`, to run the `hf` CLI through `uvx`.
- [Babashka](https://babashka.org) (`bb`) and [runme](https://runme.dev).
- For the oxinfer variants: `oxinfer`.
- For Loyal: `~/proj/loyal-6gb`, with its `setup` cell complete.

## Setup

This cell checks the tools, builds llama.cpp at the pinned release and downloads all models.
Each step is safe to run again.

```sh {"name":"setup"}
bb scripts/evals.clj setup
```

To get the files of one model only, run `bb scripts/evals.clj fetch-models minico`.

## Tasks

| Task | Check |
|---|---|
| `logic` | The answer contains the correct number. |
| `code` | The Python function passes tests in a sandbox without network and file writes. |
| `long-log` | The model finds one entry in a log of 150 lines. |
| `tool` | The model calls the `web_fetch` tool with the correct URL. |

An answer can have 6,000 tokens, reasoning included.
The client measures speed in the same way for each engine.

This cell runs all variants of all models, one server at a time.
It takes some hours.

```sh {"name":"compare"}
bb scripts/evals.clj compare
```

To run one model or one variant, add its name: `bb scripts/evals.clj compare minico`.

## Coding test

An agent works on real tasks in a copy of [ouou-lint](https://github.com/signalpillar/ouou-lint), at a pinned commit.
The agent is [pi](https://pi.dev), with the tools read, bash, edit and write, and with its own empty settings.
Each run has a context of 32,768 tokens and a limit of 40 minutes.

| Task | Type | Work |
|---|---|---|
| `file-names` | bug | The linter skips files with a space or a non-ASCII character in the name. |
| `large-hunk` | bug | The linter cuts a large change, and does not check the rest. |
| `json-output` | feature | Add `--format json`, with tests and documentation. |

A task passes when the hidden tests in `coding/hidden` and the original tests of the project pass.
The agent cannot see the hidden tests.
The agent and all code that it runs are in the sandbox `engines/agent.sb`.
It can use only the folder of its run and the local model server.

This cell proves the hidden tests: they fail on the original code and pass with `coding/reference.patch`.

```sh {"name":"check-coding"}
bb scripts/evals.clj check-coding
```

These cells run all three tasks with one model.

```sh {"name":"code-neutrino2"}
bb scripts/evals.clj code neutrino2-draft
```

```sh {"name":"code-ora"}
bb scripts/evals.clj code ora-2.5bpw-draft
```

The `report` cell also writes this table.
Each result file records the commit of the project, a hash of the tasks and hidden tests, and the version of `pi`.
Compare only results where these are the same.
The changes that each model made are in `results/coding/*.patch`.

<!-- coding:start -->
| Variant | Task | Result | Hidden tests | Minutes | Turns | Tool errors | Output tokens |
|---|---|---|---|---:|---:|---:|---:|
<!-- coding:end -->

## Add a model

1. Add `models/<name>.edn` with the downloads, the request settings and the variants.
2. Run `bb scripts/evals.clj fetch-models <name>`, then `bb scripts/evals.clj compare <name>`.
3. Run `runme run report`.
4. Add a section below.

## Models

### Muse Glimmer 1.5 30B

[Model card](https://huggingface.co/meta-models/Muse-Glimmer-1.5-30B-GGUF).
Settings: `models/glimmer.edn`.

- It passed all four tasks on llama.cpp and on oxinfer.
- Without the draft model, both engines decode at the same speed.
- The DFlash-2 draft model makes decoding 1.5 to 1.6 times faster.
- oxinfer processed the long prompt 14% to 27% faster than llama.cpp.

```sh {"name":"compare-glimmer"}
bb scripts/evals.clj compare glimmer
```

### Muse Glimmer 1.5 30B, Ora quantization

[Model card](https://huggingface.co/oracomputing/Muse-Glimmer-1.5-30B-Ora-GGUF).
Settings: `models/glimmer-ora.edn`.
It uses the draft model from `models/glimmer.edn`.

- The files are 4.6 GiB (3.1 bits) and 6.3 GiB (2.5 bits) smaller than the Q4_K file.
- With the draft model, the 2.5-bit file passed all 12 runs, the same as the Q4_K file.
- The 3.1-bit file passed 11 of 12 runs.
  With seed 42 it listed log entries in a loop until the token limit.
- `llama-bench` on AC power with pauses gives 10.3 tokens/s for 2.5 bits, 9.1 for 3.1 bits and 8.0 for Q4_K.
  Without pauses, the order was the opposite, because the Mac gets slower during long runs.
- With the draft model, the three files have almost the same speed.

```sh {"name":"compare-glimmer-ora"}
bb scripts/evals.clj compare glimmer-ora
```

### Gemma 4 E4B on the Apple Neural Engine

[Model card](https://huggingface.co/KamilPyc/gemma-4-E4B-it-coreai).
Settings: `models/gemma4-e4b-ane.edn` and `engines/litert.json`.
It needs macOS 27 or later.
Google's LiteRT-LM runs the text part on the Neural Engine, so the GPU stays free.
The context is 8,192 tokens for the prompt and the answer together.

- It passed logic, long-log and tool, with and without thinking.
- It failed code in both modes.
  With thinking, the code accepts a repeated unit such as `1h1h`.
- Without thinking, all four tasks take less than one minute.
- It ignores the seed, so more runs give the same text.
- The server does not send the thinking text.

This cell installs the engine at the versions that the author tested.

```sh {"name":"install-litert"}
bb scripts/evals.clj install-litert
```

```sh {"name":"compare-gemma4-e4b-ane"}
bb scripts/evals.clj compare gemma4-e4b-ane
```

### Neutrino-2 26.4B

[Model card](https://huggingface.co/FermionResearch/Neutrino-2).
Settings: `models/neutrino2.edn`.
The license is free for personal use and research.
Larger companies need a paid license.

It is a compressed Inkling-2-Mini, a mixture-of-experts model.
Each layer has 128 experts, and 8 of them work on each token.
The middle 12 of its 24 layers run three times with the same weights.

The model runs only in its own runtime, and a part of that runtime is a closed binary.
Thus it runs in the macOS sandbox `engines/neutrino.sb`:

- It can read its runtime and its two weight files, but no other user files.
- It can write only in `engines/neutrino-home` and the system temp folders.
- It has no network, except its server on this Mac.

It passed all 12 runs with the draft model, and all four tasks without it.
The draft model makes decoding 1.7 times faster.
The model card states 102 tokens/s on a MacBook Air M5 for JSON text, and 44 without the draft model.
This project measured 58 and 35 on its own tasks.

This cell installs the pinned runtime from wheels and then checks the sandbox.

```sh {"name":"install-neutrino"}
bb scripts/evals.clj install-neutrino
```

```sh {"name":"compare-neutrino2"}
bb scripts/evals.clj compare neutrino2
```

### Loyal 6GB

[Model card](https://huggingface.co/LoyalAI/loyal-6gb).
Settings: `models/loyal.edn`.
It needs a patched llama.cpp, which `~/proj/loyal-6gb` builds.

- It passed logic, long-log and tool.
- It failed code: it used all 6,000 tokens for reasoning and gave no answer.

```sh {"name":"compare-loyal"}
bb scripts/evals.clj compare loyal
```

### Minico M2.1 1.7B

[Model card](https://huggingface.co/Mincofficial/Minico-M2.1-1.7B-GGUF).
Settings: `models/minico.edn`.
The license does not permit commercial use by companies with an annual revenue of $10 million or more.

- It passed logic and tool in all runs.
- It failed code in all runs, also with a limit of 16,000 tokens.
  With enough room it writes working code, but the code accepts invalid input such as `1h 30m` and `-5s`.
- It passed long-log in 1 of 3 runs with 6,000 tokens, and in 2 of 3 runs with 16,000.
- `llama-bench` gives 94 tokens/s for Q4_K_M and 72 for Q6_K, on battery with Low Power Mode off.
  The author states 98 for Q4_K_M on a MacBook Air M5.

```sh {"name":"compare-minico"}
bb scripts/evals.clj compare minico
```
