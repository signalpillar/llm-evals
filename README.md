---
shell: bash
---

# Local LLM evaluations

**Which local model is useful on a laptop?**
This project runs local models on one Mac, with the same tasks and the same measurements.

> [!IMPORTANT]
> **This is a record of what I tried, not a benchmark.**
> I tested on one device, my own laptop, with a few tasks that matter to me.
> I did not try all settings, model versions or use cases, so your result can be different.
> The scripts, settings and answers are here, so you can repeat the tests.

> [!TIP]
> The short answer for a base M5 with 32 GB of memory:
> - **For almost everything: Qwen4 35B, GSQ-RCO Q3_K.** It solved 8 of 9 coding tasks, each in less than 8 minutes, reads images, and needs 16 GiB of memory.
> - **With less free memory: Inkling-2-Mini Thinkingless** (12 GiB). It solved 8 of 9 too, in about 9 minutes each.
> - **With very little free memory: Neutrino-2** (5 GiB), with a closed runtime in a sandbox. It is fast for short answers, but weak as an agent.

[Quick start](#quick-start) · [Results](#results) · [Choose a model](#choose-a-model) · [How it works](#how-it-works) · [Coding test](#coding-test) · [What we learned](#what-we-learned) · [Notes for each model](docs/MODELS.md) · [Why we like this setup](WHY.md)

## Quick start

You need a Mac with Apple Silicon, about 10 GB of free disk space, and [Homebrew](https://brew.sh).

```sh
brew install mise
git clone https://github.com/signalpillar/llm-evals.git
cd llm-evals
mise trust && mise install           # all other tools, at pinned versions
mise exec -- runme run setup         # Neutrino-2, a download of 4.6 GiB
mise exec -- runme run serve         # start it
```

Then ask from a second terminal:

```sh {"name":"ask"}
curl -s http://127.0.0.1:8090/v1/chat/completions -H 'Content-Type: application/json' -d '{"model":"neutrino-2","messages":[{"role":"user","content":"Explain speculative decoding in two sentences."}]}' | python3 -c 'import json,sys; print(json.load(sys.stdin)["choices"][0]["message"]["content"])'
```

Or connect a chat app to `http://127.0.0.1:8090/v1`, with the model name `neutrino-2`.

> [!IMPORTANT]
> Neutrino-2 is free for personal use and research, but larger companies need a paid license.
> A part of its runtime is a closed binary, so this project runs it [in a sandbox](docs/MODELS.md#neutrino-2-264b).

If your shell activates [mise](https://mise.jdx.dev), you do not need `mise exec --`.
The rest of this document leaves it out.

## Results

The best variant of each model, from 28 December 2026 to 2 January 2027:

| Model | Logic | Code | Long log | Tool call | Images | Tokens/s | Minutes for all four |
|---|:---:|:---:|:---:|:---:|:---:|---:|---:|
| **Qwen4 35B, GSQ-RCO Q3_K** | ✅ | ✅ | ✅ | ✅ | ✅ | 51 | **0.7** |
| **Neutrino-2** | ✅ | ✅ | ✅ | ✅ | text only | 58 | 0.9 |
| **Qwen4 35B, UD-Q4_K_XL** | ✅ | ✅ | ✅ | ✅ | ❌ no memory | 37 | 1.0 |
| Qwen4 35B, 6-bit, OXIL | ✅ | ⚠️ 1 of 3 | ✅ | ✅ | ❌ not with HYPREX | 39 | 1.0 |
| **Qwen4 35B, IQ4_XS** | ✅ | ⚠️ 2 of 3 | ✅ | ✅ | ✅ | 30 | 1.2 |
| **Inkling-2-Mini Thinkingless, IQ3_M** | ✅ | ✅ | ✅ | ✅ | ✅ | 24 | 1.6 |
| **Caveling-2-Mini, IQ3_S** | ✅ | ✅ | ✅ | ✅ | ✅ | 21 | 1.9 |
| **Inkling-2-Mini, IQ3_S** | ✅ | ✅ | ✅ | ✅ | ✅ | 20 | 2.5 |
| Inkling-2-Mini, MLX 4-bit, OXIL | ✅ | ✅ | ✅ | ✅ | text only | 27 | 2.5 |
| Ternary Bonsai 2.5 27B, Q2_0 | ✅ | ✅ | ✅ | ✅ | ✅ | 15 | 4.6 |
| **Glimmer, Ora 2.5-bit** | ✅ | ✅ | ✅ | ✅ | ✅ | 10 | 7.5 |
| Glimmer, Q4_K | ✅ | ✅ | ✅ | ✅ | not tested | 10 | 8.3 |
| Glimmer, Ora 3.1-bit | ✅ | ✅ | ⚠️ 2 of 3 | ✅ | not tested | 12 | 8.9 |
| Gemma 4 E4B, Neural Engine | ✅ | ❌ | ✅ | ✅ | ✅ | 46 | **0.9** |
| Minico M2.1, 16K tokens | ✅ | ❌ | ⚠️ 2 of 3 | ✅ | text only | 50 | 8.7 |
| Loyal 6GB | ✅ | ❌ | ✅ | ✅ | text only | 9 | 14.6 |

**Images** is a separate test: the model reads four numbers from a [photo of a receipt](inputs/receipt.jpeg), three times.
Its time is not in the last column.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#5B2EFF"}}}}%%
xychart-beta horizontal
    title "Minutes for all four tasks - shorter is better"
    x-axis ["Qwen4 GSQ", "Neutrino-2", "Gemma 4", "Qwen4 Q4", "Thinkingless", "Caveling", "Inkling", "Bonsai", "Ora 2.5", "Glimmer", "Minico", "Ora 3.1", "Loyal"]
    y-axis "Minutes" 0 --> 15
    bar [0.7, 0.9, 0.9, 1.0, 1.6, 1.9, 2.5, 4.6, 7.5, 8.3, 8.7, 8.9, 14.6]
```

> [!NOTE]
> Four tasks are a small test.
> They show if a model is usable, not which model is better at difficult work.
> The Minico runs were on battery, and Loyal ran only once.

<details>
<summary><b>All variants and all numbers</b></summary>

<!-- results:start -->
| Variant | logic | code | long-log | tool | image | Decode (tokens/s) | Prompt (tokens/s) | Output tokens per run | Minutes per run |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| ajax-9b-draft | 0/3 | 0/3 | 3/3 | 3/3 | 3/3 | 29.3 | 393 | 10650 | 6.2 |
| bonsai-q2-draft | 3/3 | 3/3 | 3/3 | 3/3 | 3/3 | 15.2 | 131 | 3975 | 4.6 |
| caveling-iq3s | 3/3 | 3/3 | 3/3 | 3/3 | 3/3 | 20.9 | 196 | 2129 | 1.9 |
| gemma4-e4b-ane-think | 1/1 | 0/1 | 1/1 | 1/1 | - | 22.3 (total time) | - | 6307 | 4.7 |
| gemma4-e4b-ane | 1/1 | 0/1 | 1/1 | 1/1 | 3/3 | 45.9 | 1373 | 2143 | 0.9 |
| glimmer-llamacpp | 1/1 | 1/1 | 1/1 | 1/1 | - | 4.9 | 73 | 4860 | 17.9 |
| glimmer-llamacpp-draft | 3/3 | 3/3 | 3/3 | 3/3 | - | 10.1 | 94 | 4795 | 8.3 |
| glimmer-oxinfer | 1/1 | 1/1 | 1/1 | 1/1 | - | 5.0 | 93 | 5219 | 18.5 |
| glimmer-oxinfer-draft | 1/1 | 1/1 | 1/1 | 1/1 | - | 7.3 | 84 | 5388 | 13.3 |
| ora-3.1bpw-draft | 3/3 | 3/3 | 2/3 | 3/3 | - | 11.6 | 89 | 5884 | 8.9 |
| ora-2.5bpw-draft | 3/3 | 3/3 | 3/3 | 3/3 | 3/3 | 10.4 | 94 | 4435 | 7.5 |
| ora-3.1bpw | 1/1 | 1/1 | 0/1 | 1/1 | - | 5.5 | 80 | 8792 | 28.1 |
| ora-2.5bpw | 1/1 | 1/1 | 1/1 | 1/1 | - | 5.9 | 79 | 4665 | 14.3 |
| inkling-iq3s | 3/3 | 3/3 | 3/3 | 3/3 | 3/3 | 19.9 | 171 | 2770 | 2.5 |
| inkling-iq3s-draft | 1/1 | 1/1 | 1/1 | 1/1 | - | 20.6 | 189 | 2819 | 2.7 |
| inkling-q2kxl | 3/3 | 3/3 | 3/3 | 3/3 | - | 20.9 | 180 | 3744 | 3.1 |
| inkling-thinkingless | 3/3 | 3/3 | 3/3 | 3/3 | 3/3 | 24.2 | 213 | 2086 | 1.6 |
| loyal-llamacpp | 1/1 | 0/1 | 1/1 | 1/1 | text only | 9.2 | 100 | 7451 | 14.6 |
| minico-llamacpp-medium | 3/3 | 0/3 | 1/3 | 3/3 | text only | 48.8 | 1234 | 14108 | 4.8 |
| minico-llamacpp-low | 3/3 | 0/3 | 0/3 | 3/3 | text only | 49.8 | 1603 | 10183 | 3.4 |
| minico-llamacpp-medium-16k | 3/3 | 0/3 | 2/3 | 3/3 | text only | 49.5 | 1759 | 25850 | 8.7 |
| neutrino2-draft | 3/3 | 3/3 | 3/3 | 3/3 | text only | 57.9 | 355 | 2149 | 0.9 |
| neutrino2 | 1/1 | 1/1 | 1/1 | 1/1 | text only | 34.7 | 329 | 2053 | 1.2 |
| oxil-inkling | 3/3 | 3/3 | 3/3 | 3/3 | text only | 27.4 | 354 | 3723 | 2.5 |
| oxil-qwen4-6bit | 3/3 | 1/3 | 3/3 | 3/3 | - | 38.8 | 193 | 1921 | 1.0 |
| qwen4-iq4xs-draft | 3/3 | 2/3 | 3/3 | 3/3 | 3/3 | 29.8 | 274 | 1919 | 1.2 |
| qwen4-iq4xs | 1/1 | 1/1 | 1/1 | 1/1 | - | 23.2 | 321 | 1850 | 1.7 |
| qwen4-gsq-q3k-draft | 3/3 | 3/3 | 3/3 | 3/3 | 3/3 | 50.6 | 468 | 1908 | 0.7 |
| qwen4-q4kxl-draft | 3/3 | 3/3 | 3/3 | 3/3 | - | 37.0 | 340 | 1981 | 1.0 |
<!-- results:end -->

- Each task column shows the passed runs. The second number is the number of runs.
- `Prompt` is the speed for the first long-log request, which has 4,600 to 5,900 tokens.
- `(low power)` marks a run in Low Power Mode. Its speed is not valid.
- `(total time)` marks a server that hides the thinking text.
  Its speed includes the time to process the prompt, so the real decode speed is higher.
- Other apps were open during all runs, so the Mac can be faster than these numbers.

This cell writes the table from the files in `results/`:

```sh {"name":"report"}
bb scripts/evals.clj report
```

</details>

## Choose a model

```mermaid
flowchart TD
    A([How much memory is free?]) --> B{"18 GiB<br/>or more?"}
    B -->|yes| Q["<b>Qwen4 35B, GSQ-RCO Q3_K</b><br/>code, images, general questions<br/>runme run serve-for-coding"]
    B -->|no| C{"14 GiB<br/>or more?"}
    C -->|yes| T["<b>Inkling-2-Mini Thinkingless</b><br/>bb scripts/evals.clj serve inkling-thinkingless"]
    C -->|no| D{"Is a closed runtime<br/>in a sandbox OK?"}
    D -->|yes| N["<b>Neutrino-2</b><br/>short answers, text only<br/>runme run serve-fastest"]
    D -->|no| G["<b>Gemma 4 E4B</b><br/>simple questions, no code<br/>runme run serve-gemma"]
```

### Start the recommended model for a task

| You want | Command | Model now | Install it once |
|---|---|---|---|
| The fastest answers | `runme run serve-fastest` | Neutrino-2, closed runtime | `runme run setup` |
| A good general model | `runme run serve-good-generic` | Qwen4 35B, GSQ-RCO Q3_K, also reads images, needs 16 GiB of memory | `runme run setup-recommended` |
| An agent that changes code | `runme run serve-for-coding` | The same model | `runme run setup-recommended` |

```sh {"name":"setup-recommended"}
bb scripts/evals.clj setup qwen4-gsq
```

```sh {"name":"serve-fastest"}
bb scripts/evals.clj serve fastest
```

```sh {"name":"serve-good-generic"}
bb scripts/evals.clj serve good-generic
```

```sh {"name":"serve-for-coding"}
bb scripts/evals.clj serve coding
```

The list is in `config.edn` (`:recommended`), so the commands stay the same when a better model arrives.

### Start a specific model

Install a model once, then start it.
Each step is safe to run again.

**Neutrino-2** - a download of 4.6 GiB, model name `neutrino-2`

```sh {"name":"setup"}
bb scripts/evals.clj setup neutrino2
```

```sh {"name":"serve"}
bb scripts/evals.clj serve neutrino2-draft
```

**Qwen4 35B, IQ4_XS** - a download of 31 GiB and a build of llama.cpp, model name `local`

```sh {"name":"setup-qwen4"}
bb scripts/evals.clj setup qwen4
```

```sh {"name":"serve-qwen4"}
bb scripts/evals.clj serve qwen4-iq4xs-draft
```

**Inkling-2-Mini, IQ3_S** - a download of 11 GiB and a build of llama.cpp, model name `local`

```sh {"name":"setup-inkling"}
bb scripts/evals.clj setup inkling
```

```sh {"name":"serve-inkling"}
bb scripts/evals.clj serve inkling-iq3s
```

**Glimmer, Ora 2.5-bit** - a download of 20 GiB and a build of llama.cpp, model name `local`

```sh {"name":"setup-glimmer"}
bb scripts/evals.clj setup glimmer-ora
```

```sh {"name":"serve-glimmer"}
bb scripts/evals.clj serve ora-2.5bpw-draft
```

**Gemma 4 E4B** - for quick questions about long text, while the GPU stays free.
A download of 3.7 GiB, needs macOS 27 or later, model name `model/gemma-4-E4B-it_coreai_8k_vision.litertlm`

```sh {"name":"setup-gemma"}
bb scripts/evals.clj setup gemma4-e4b-ane
```

```sh {"name":"serve-gemma"}
bb scripts/evals.clj serve gemma4-e4b-ane
```

<details>
<summary><b>Ports, context size and the other models</b></summary>

- Each model starts on http://127.0.0.1:8090/v1 with an OpenAI-compatible API.
  Run one model at a time, and press Ctrl-C to stop it.
- To use another port, add it: `bb scripts/evals.clj serve neutrino2-draft 8091`.
- The context is 32,768 tokens (`:serve` in `config.edn`).
  The file of Gemma fixes 8,192.
- Neutrino-2 used about 5 GiB of memory, and Ora 2.5-bit Glimmer needs more than 10 GiB.
- Other models: `bb scripts/evals.clj setup glimmer`, `minico` or `loyal`.
  To start another variant, use its name from the table of all variants.
- Without a name, `setup` installs all models and needs about 60 GB of disk space.
- `mise.toml` does not contain oxinfer, so install it yourself for the oxinfer variants.

</details>

## How it works

Each model is one small data file.
One script starts one server at a time, sends the same requests, and checks the answers.

```mermaid
flowchart LR
    M["models/*.edn<br/>one file for each model"] --> E["scripts/evals.clj<br/>Babashka"]
    C["config.edn<br/>tasks and settings"] --> E
    E -->|starts one server| S{{"llama.cpp, oxinfer,<br/>LiteRT-LM or Neutrino-2"}}
    S -->|streamed answers| E
    E --> K["Checks and<br/>time measurement"]
    K --> R["results/*.edn<br/>all answers"]
    R -->|report| T["Tables in<br/>this README"]
```

| Task | What the model must do |
|---|---|
| 🧩 `logic` | Give the correct number. |
| 💻 `code` | Write a Python function that passes tests, in a sandbox without network and file writes. |
| 🔎 `long-log` | Find one entry in a log of 150 lines. |
| 🔧 `tool` | Call the `web_fetch` tool with the correct URL. |

An answer can have 6,000 tokens, reasoning included.

This command runs all tests of one or more models, one after the other: the short tasks, the images and three coding runs.
It can run the whole night:

```sh {"name":"test","excludeFromRunAll":"true"}
bb scripts/evals.clj test qwen4
```

- With more than one model, it first takes a sample: each model does the four short tasks one time.
  Then the most promising model gets its full test first.
  Fewer failed tasks are better, then less time.
- A model that fails 2 or more of the 4 tasks in the sample gets no full test.
  To test it anyway, give its name alone.
- It waits while the charger is not connected, Low Power Mode is on, the Mac sleeps, or another model runs.
- It makes a pause of 2 minutes after each part, so that the Mac cools down.
- When one part fails, it continues with the next part, and then with the next model.
- If you stop it with Ctrl-C, run the same command again.
  Parts with complete results do not run again.
- To repeat a complete part, delete its file in `results/` first.

These commands ask a model web research questions in the app [Odysseus](https://github.com/odysseus-dev/odysseus).
Docker must run, and each call adds one run of all questions in `odysseus/questions.edn`:

```sh {"name":"odysseus","excludeFromRunAll":"true"}
bb scripts/evals.clj install-odysseus
bb scripts/evals.clj odysseus ajax
bb scripts/evals.clj stop-odysseus
```

This command compares the pure speed of llama.cpp models, in turns and without draft models:

```sh {"name":"speed","excludeFromRunAll":"true"}
bb scripts/evals.clj speed inkling-iq3s caveling-iq3s
```

This cell runs only the short tasks, with all variants:

```sh {"name":"compare"}
bb scripts/evals.clj compare
```

This cell shows how far a test or a speed comparison is, and refreshes every 5 seconds until Ctrl-C.
It only reads files, so it does not disturb the test:

```sh {"name":"status"}
bb scripts/status.clj
```

To see another variant, add its name: `bb scripts/status.clj inkling-iq3s`.

This cell runs the image test with each model that reads images:

```sh {"name":"images"}
bb scripts/evals.clj images
```

The rows of the receipt are slanted, so the model must connect each name with the correct price.
All eight models gave the correct answer in all three runs:

| Model | Correct | Seconds for each answer |
|---|---:|---:|
| Gemma 4 E4B, Neural Engine | 3 of 3 | 5 |
| Qwen4 35B, GSQ-RCO Q3_K | 3 of 3 | 5 |
| Qwen4 35B, IQ4_XS | 3 of 3 | 6 |
| Inkling-2-Mini, IQ3_S | 3 of 3 | 11 |
| Caveling-2-Mini, IQ3_S | 3 of 3 | 15, while a video played on the same Mac |
| Inkling-2-Mini Thinkingless, IQ3_M | 3 of 3 | 11 |
| Ternary Bonsai 2.5 27B, Q2_0 | 3 of 3 | 15 |
| Glimmer, Ora 2.5-bit | 3 of 3 | 84 |

The `serve` command loads the image file of a model, and the other tests do not.

> [!WARNING]
> Without a name, `compare` runs all variants of all models and takes some hours.
> For one model, add its name: `bb scripts/evals.clj compare minico`.

### What "draft" means

A variant with `draft` in its name uses a second, small model that guesses the next tokens.
The large model checks all guesses in one step.
This method is speculative decoding.

```mermaid
sequenceDiagram
    participant D as Small draft model
    participant L as Large model
    participant A as Answer
    D->>L: Guess: "the cat sat in"
    Note over L: Checks all four<br/>words in one step
    L->>A: Keeps "the cat sat"
    L->>A: Replaces "in" with "on"
    Note over D,A: Four words in one step of the large model
```

Not all guesses are correct, so decoding was 1.5 to 1.8 times faster in our tests.
The quality stays the same, and it needs some more memory.

## Coding test

> [!NOTE]
> **Qwen4 35B, GSQ-RCO Q3_K, is the most useful model here: it solved 8 of 9 tasks, each in less than 8 minutes.**
> Two other versions of Qwen4 solved 7 of 9 in 10 minutes, and Inkling-2-Mini Thinkingless solved 6 of 9 in 10 minutes and 8 of 9 in 20.
> The slowest model is the most reliable one: Glimmer (Ora 2.5-bit) solved 9 of 9, but none in less than 20 minutes.
> Inkling-2-Mini also solved 6 of 9, but only 2 in 10 minutes, and Neutrino-2 solved 4 of 9.
> The smaller file of Inkling-2-Mini (Q2_K_XL) solved only 3 of 9.
> Three tasks from one project are still a small test.

An agent works on real tasks in a copy of [ouou-lint](https://github.com/signalpillar/ouou-lint), at a pinned commit.
The agent is [pi](https://pi.dev), with a context of 32,768 tokens and a limit of 20 minutes for each task.
The tests until Caveling-2-Mini had a limit of 40 minutes.

The column **In 10 minutes** says if a model is useful in daily work.
The column **Solved at all** says if it is able to do the task.

```mermaid
flowchart LR
    P["New clone at<br/>a pinned commit"] --> A
    subgraph SB["Sandbox: no internet, no user files"]
        A["Agent pi<br/>read, bash, edit, write"]
    end
    A <-->|local port| L["Local model"]
    A --> D["Code changes"]
    D --> H{"Hidden tests and<br/>original tests"}
    H -->|all pass| OK["✅ pass"]
    H -->|one fails| NO["❌ FAIL"]
```

| Task | Type | Work |
|---|---|---|
| `file-names` | 🐞 bug | The linter skips files with a space or a non-ASCII character in the name. |
| `large-hunk` | 🐞 bug | The linter cuts a large change, and does not check the rest. |
| `json-output` | ✨ feature | Add `--format json`, with tests and documentation. |

<!-- coding:start -->
| Variant | file-names | large-hunk | json-output | In 10 minutes | In 20 minutes | Solved at all | Average minutes |
|---|---:|---:|---:|---:|---:|---:|---:|
| ajax-9b-draft | 0/3 | 0/3 | 2/3 | **0/9** | 2/9 | 2/9 | 18.2 |
| bonsai-q2-draft | 0/3 | 1/3 | 3/3 | **1/9** | 4/9 | 4/9 | 15.9 |
| caveling-iq3s | 1/3 | 2/3 | 3/3 | **6/9** | 6/9 | 6/9 | 9.2 |
| inkling-iq3s | 1/3 | 2/3 | 3/3 | **2/9** | 6/9 | 6/9 | 11.8 |
| inkling-iq3s-cpu | 1/1 | 1/1 | 1/1 | **0/3** | 1/3 | 3/3 | 31.1 |
| inkling-q2kxl | 0/3 | 0/3 | 3/3 | **3/9** | 3/9 | 3/9 | 12.5 |
| inkling-thinkingless | 3/3 | 2/3 | 3/3 | **6/9** | 8/9 | 8/9 | 9.2 |
| neutrino2-draft | 0/3 | 1/3 | 3/3 | **4/9** | 4/9 | 4/9 | 6.9 |
| ora-2.5bpw-draft | 3/3 | 3/3 | 3/3 | **0/9** | 0/9 | 9/9 | 34.7 |
| oxil-inkling | 1/3 | 0/3 | 2/3 | **0/9** | 3/9 | 3/9 | 14.1 |
| oxil-qwen4-6bit | 1/3 | 3/3 | 3/3 | **7/9** | 7/9 | 7/9 | 5.5 |
| qwen4-gsq-q3k-draft | 3/3 | 2/3 | 3/3 | **8/9** | 8/9 | 8/9 | 3.7 |
| qwen4-iq4xs-draft | 2/3 | 1/3 | 3/3 | **6/9** | 6/9 | 6/9 | 9.1 |
| qwen4-q4kxl-draft | 2/3 | 2/3 | 3/3 | **7/9** | 7/9 | 7/9 | 4.3 |

<details>
<summary><b>Each run</b></summary>

| Variant | Task | Run | Result | Hidden tests | Minutes | Turns | Tool errors | Output tokens |
|---|---|---:|---|---|---:|---:|---:|---:|
| ajax-9b-draft | file-names | 1 | FAIL | 1/4 | 8.7 | 42 | 16 | 14273 |
| ajax-9b-draft | file-names | 2 | FAIL | 1/4 | 15.4 | 55 | 11 | 17739 |
| ajax-9b-draft | file-names | 3 | FAIL (time limit) | 1/4 | 20.0 | 67 | 15 | 21866 |
| ajax-9b-draft | large-hunk | 1 | FAIL (time limit) | 0/4 | 20.0 | 39 | 10 | 21603 |
| ajax-9b-draft | large-hunk | 2 | FAIL | 0/4 | 19.5 | 29 | 3 | 22787 |
| ajax-9b-draft | large-hunk | 3 | FAIL (time limit) | 1/4 | 20.0 | 26 | 1 | 21732 |
| ajax-9b-draft | json-output | 1 | pass (time limit) | 4/4 | 20.0 | 43 | 8 | 14172 |
| ajax-9b-draft | json-output | 2 | FAIL (time limit) | 3/4 | 20.0 | 49 | 4 | 11687 |
| ajax-9b-draft | json-output | 3 | pass (time limit) | 4/4 | 20.0 | 56 | 10 | 14836 |
| bonsai-q2-draft | file-names | 1 | FAIL (time limit) | 1/4 | 20.0 | 11 | 0 | 7046 |
| bonsai-q2-draft | file-names | 2 | FAIL (time limit) | 3/4 | 20.0 | 14 | 0 | 11452 |
| bonsai-q2-draft | file-names | 3 | FAIL (time limit) | 1/4 | 20.0 | 12 | 1 | 9451 |
| bonsai-q2-draft | large-hunk | 1 | pass (time limit) | 4/4 | 20.0 | 18 | 2 | 13069 |
| bonsai-q2-draft | large-hunk | 2 | FAIL (time limit) | 3/4 | 20.0 | 7 | 1 | 10752 |
| bonsai-q2-draft | large-hunk | 3 | FAIL | 1/4 | 12.3 | 3 | 0 | 8445 |
| bonsai-q2-draft | json-output | 1 | pass | 4/4 | 10.6 | 12 | 0 | 6999 |
| bonsai-q2-draft | json-output | 2 | pass | 4/4 | 10.7 | 14 | 0 | 6109 |
| bonsai-q2-draft | json-output | 3 | pass | 4/4 | 9.5 | 11 | 0 | 5648 |
| caveling-iq3s | file-names | 1 | FAIL | 3/4 | 16.5 | 28 | 6 | 8916 |
| caveling-iq3s | file-names | 2 | FAIL | 3/4 | 11.7 | 26 | 2 | 8557 |
| caveling-iq3s | file-names | 3 | pass | 4/4 | 10.0 | 24 | 1 | 8068 |
| caveling-iq3s | large-hunk | 1 | FAIL | 1/4 | 11.4 | 4 | 0 | 8317 |
| caveling-iq3s | large-hunk | 2 | pass | 4/4 | 9.1 | 10 | 1 | 7706 |
| caveling-iq3s | large-hunk | 3 | pass | 4/4 | 8.3 | 11 | 0 | 6942 |
| caveling-iq3s | json-output | 1 | pass | 4/4 | 5.7 | 14 | 0 | 3260 |
| caveling-iq3s | json-output | 2 | pass | 4/4 | 5.2 | 15 | 0 | 3277 |
| caveling-iq3s | json-output | 3 | pass | 4/4 | 5.2 | 12 | 0 | 3359 |
| inkling-iq3s | file-names | 1 | FAIL | 3/4 | 10.2 | 21 | 1 | 8532 |
| inkling-iq3s | file-names | 2 | FAIL | 3/4 | 19.9 | 24 | 2 | 14815 |
| inkling-iq3s | file-names | 3 | pass | 4/4 | 12.4 | 22 | 1 | 9291 |
| inkling-iq3s | large-hunk | 1 | FAIL | 1/4 | 9.3 | 4 | 0 | 8321 |
| inkling-iq3s | large-hunk | 2 | pass | 4/4 | 12.4 | 10 | 1 | 9793 |
| inkling-iq3s | large-hunk | 3 | pass | 4/4 | 16.3 | 13 | 0 | 12395 |
| inkling-iq3s | json-output | 1 | pass | 4/4 | 7.1 | 10 | 0 | 5123 |
| inkling-iq3s | json-output | 2 | pass | 4/4 | 10.9 | 26 | 0 | 6762 |
| inkling-iq3s | json-output | 3 | pass | 4/4 | 7.4 | 16 | 0 | 5021 |
| inkling-iq3s-cpu | file-names | 1 | pass (time limit) | 4/4 | 40.0 | 20 | 2 | 7510 |
| inkling-iq3s-cpu | large-hunk | 1 | pass | 4/4 | 34.9 | 8 | 1 | 9761 |
| inkling-iq3s-cpu | json-output | 1 | pass | 4/4 | 18.5 | 13 | 0 | 4629 |
| inkling-q2kxl | file-names | 1 | FAIL | 1/4 | 22.3 | 37 | 3 | 14138 |
| inkling-q2kxl | file-names | 2 | FAIL | 1/4 | 14.9 | 27 | 2 | 10773 |
| inkling-q2kxl | file-names | 3 | FAIL | 3/4 | 16.6 | 34 | 2 | 12969 |
| inkling-q2kxl | large-hunk | 1 | FAIL | 3/4 | 15.2 | 15 | 1 | 9292 |
| inkling-q2kxl | large-hunk | 2 | FAIL | 1/4 | 9.2 | 4 | 0 | 8321 |
| inkling-q2kxl | large-hunk | 3 | FAIL | 1/4 | 9.0 | 3 | 0 | 8278 |
| inkling-q2kxl | json-output | 1 | pass | 4/4 | 9.9 | 17 | 0 | 6428 |
| inkling-q2kxl | json-output | 2 | pass | 4/4 | 8.4 | 18 | 0 | 5767 |
| inkling-q2kxl | json-output | 3 | pass | 4/4 | 7.3 | 16 | 0 | 4849 |
| inkling-thinkingless | file-names | 1 | pass | 4/4 | 8.6 | 19 | 0 | 8692 |
| inkling-thinkingless | file-names | 2 | pass | 4/4 | 9.4 | 19 | 0 | 9242 |
| inkling-thinkingless | file-names | 3 | pass | 4/4 | 12.6 | 28 | 3 | 11780 |
| inkling-thinkingless | large-hunk | 1 | pass | 4/4 | 7.2 | 6 | 0 | 7486 |
| inkling-thinkingless | large-hunk | 2 | pass | 4/4 | 10.5 | 10 | 1 | 10480 |
| inkling-thinkingless | large-hunk | 3 | FAIL (time limit) | 2/4 | 20.0 | 15 | 1 | 18959 |
| inkling-thinkingless | json-output | 1 | pass | 4/4 | 4.3 | 13 | 0 | 3474 |
| inkling-thinkingless | json-output | 2 | pass | 4/4 | 5.3 | 18 | 0 | 4211 |
| inkling-thinkingless | json-output | 3 | pass | 4/4 | 4.9 | 12 | 0 | 3675 |
| neutrino2-draft | file-names | 1 | FAIL | 1/4 | 8.9 | 30 | 1 | 18329 |
| neutrino2-draft | file-names | 2 | FAIL | 0/4 | 5.1 | 57 | 3 | 12795 |
| neutrino2-draft | file-names | 3 | FAIL | 1/4 | 7.4 | 39 | 5 | 12630 |
| neutrino2-draft | large-hunk | 1 | FAIL | 2/4 | 13.4 | 16 | 3 | 19021 |
| neutrino2-draft | large-hunk | 2 | pass | 4/4 | 6.3 | 14 | 0 | 13625 |
| neutrino2-draft | large-hunk | 3 | FAIL | 1/4 | 8.4 | 15 | 1 | 15445 |
| neutrino2-draft | json-output | 1 | pass | 4/4 | 5.9 | 26 | 4 | 7288 |
| neutrino2-draft | json-output | 2 | pass | 4/4 | 3.9 | 25 | 1 | 6759 |
| neutrino2-draft | json-output | 3 | pass | 4/4 | 2.9 | 18 | 1 | 4490 |
| ora-2.5bpw-draft | file-names | 1 | pass (time limit) | 4/4 | 40.0 | 15 | 2 | 9134 |
| ora-2.5bpw-draft | file-names | 2 | pass (time limit) | 4/4 | 40.0 | 14 | 0 | 8880 |
| ora-2.5bpw-draft | file-names | 3 | pass (time limit) | 4/4 | 40.0 | 17 | 2 | 9408 |
| ora-2.5bpw-draft | large-hunk | 1 | pass (time limit) | 4/4 | 40.0 | 8 | 0 | 13079 |
| ora-2.5bpw-draft | large-hunk | 2 | pass (time limit) | 4/4 | 40.0 | 6 | 0 | 10805 |
| ora-2.5bpw-draft | large-hunk | 3 | pass (time limit) | 4/4 | 40.0 | 5 | 0 | 8451 |
| ora-2.5bpw-draft | json-output | 1 | pass | 4/4 | 23.5 | 17 | 0 | 7245 |
| ora-2.5bpw-draft | json-output | 2 | pass | 4/4 | 23.7 | 13 | 0 | 6993 |
| ora-2.5bpw-draft | json-output | 3 | pass | 4/4 | 24.8 | 15 | 0 | 7037 |
| oxil-inkling | file-names | 1 | FAIL (time limit) | 1/4 | 20.0 | 19 | 3 | 8615 |
| oxil-inkling | file-names | 2 | FAIL (time limit) | 1/4 | 20.0 | 20 | 0 | 8619 |
| oxil-inkling | file-names | 3 | pass (time limit) | 4/4 | 20.0 | 17 | 1 | 9061 |
| oxil-inkling | large-hunk | 1 | FAIL | 1/4 | 7.6 | 3 | 0 | 8276 |
| oxil-inkling | large-hunk | 2 | FAIL | 1/4 | 7.3 | 3 | 0 | 8276 |
| oxil-inkling | large-hunk | 3 | FAIL | 1/4 | 7.8 | 5 | 0 | 8442 |
| oxil-inkling | json-output | 1 | pass | 4/4 | 15.1 | 13 | 0 | 6782 |
| oxil-inkling | json-output | 2 | pass (time limit) | 4/4 | 20.0 | 18 | 0 | 7283 |
| oxil-inkling | json-output | 3 | FAIL | 0/4 | 9.4 | 6 | 0 | 8565 |
| oxil-qwen4-6bit | file-names | 1 | FAIL | 3/4 | 7.9 | 30 | 3 | 10636 |
| oxil-qwen4-6bit | file-names | 2 | FAIL | 3/4 | 8.4 | 26 | 1 | 11525 |
| oxil-qwen4-6bit | file-names | 3 | pass | 4/4 | 5.9 | 16 | 0 | 7674 |
| oxil-qwen4-6bit | large-hunk | 1 | pass | 4/4 | 3.9 | 11 | 0 | 5362 |
| oxil-qwen4-6bit | large-hunk | 2 | pass | 4/4 | 4.9 | 13 | 0 | 5931 |
| oxil-qwen4-6bit | large-hunk | 3 | pass | 4/4 | 5.2 | 14 | 0 | 6653 |
| oxil-qwen4-6bit | json-output | 1 | pass | 4/4 | 5.3 | 24 | 0 | 5441 |
| oxil-qwen4-6bit | json-output | 2 | pass | 4/4 | 4.7 | 13 | 0 | 5042 |
| oxil-qwen4-6bit | json-output | 3 | pass | 4/4 | 3.5 | 12 | 0 | 3647 |
| qwen4-gsq-q3k-draft | file-names | 1 | pass | 4/4 | 4.0 | 21 | 1 | 9216 |
| qwen4-gsq-q3k-draft | file-names | 2 | pass | 4/4 | 2.6 | 12 | 1 | 5766 |
| qwen4-gsq-q3k-draft | file-names | 3 | pass | 4/4 | 4.4 | 21 | 0 | 9521 |
| qwen4-gsq-q3k-draft | large-hunk | 1 | pass | 4/4 | 4.7 | 13 | 0 | 10007 |
| qwen4-gsq-q3k-draft | large-hunk | 2 | pass | 4/4 | 3.0 | 7 | 0 | 6402 |
| qwen4-gsq-q3k-draft | large-hunk | 3 | FAIL | 1/4 | 7.2 | 4 | 0 | 15762 |
| qwen4-gsq-q3k-draft | json-output | 1 | pass | 4/4 | 3.1 | 24 | 0 | 6078 |
| qwen4-gsq-q3k-draft | json-output | 2 | pass | 4/4 | 2.8 | 24 | 0 | 5815 |
| qwen4-gsq-q3k-draft | json-output | 3 | pass | 4/4 | 1.7 | 9 | 0 | 3196 |
| qwen4-iq4xs-draft | file-names | 1 | pass | 4/4 | 5.3 | 15 | 0 | 7291 |
| qwen4-iq4xs-draft | file-names | 2 | FAIL | 3/4 | 5.5 | 22 | 2 | 8522 |
| qwen4-iq4xs-draft | file-names | 3 | pass | 4/4 | 5.7 | 17 | 0 | 9237 |
| qwen4-iq4xs-draft | large-hunk | 1 | pass | 4/4 | 7.3 | 15 | 0 | 10310 |
| qwen4-iq4xs-draft | large-hunk | 2 | FAIL | 3/4 | 7.8 | 14 | 1 | 11575 |
| qwen4-iq4xs-draft | large-hunk | 3 | FAIL (time limit) | stopped | 40.0 | 25 | 1 | 12653 |
| qwen4-iq4xs-draft | json-output | 1 | pass | 4/4 | 4.8 | 20 | 0 | 6792 |
| qwen4-iq4xs-draft | json-output | 2 | pass | 4/4 | 3.1 | 14 | 0 | 5004 |
| qwen4-iq4xs-draft | json-output | 3 | pass | 4/4 | 2.5 | 13 | 1 | 3850 |
| qwen4-q4kxl-draft | file-names | 1 | FAIL | 3/4 | 5.5 | 18 | 1 | 10259 |
| qwen4-q4kxl-draft | file-names | 2 | pass | 4/4 | 6.2 | 21 | 0 | 11704 |
| qwen4-q4kxl-draft | file-names | 3 | pass | 4/4 | 6.1 | 21 | 1 | 11652 |
| qwen4-q4kxl-draft | large-hunk | 1 | FAIL | 3/4 | 3.3 | 7 | 0 | 5618 |
| qwen4-q4kxl-draft | large-hunk | 2 | pass | 4/4 | 4.8 | 18 | 0 | 8943 |
| qwen4-q4kxl-draft | large-hunk | 3 | pass | 4/4 | 5.0 | 6 | 0 | 9053 |
| qwen4-q4kxl-draft | json-output | 1 | pass | 4/4 | 2.7 | 13 | 0 | 4424 |
| qwen4-q4kxl-draft | json-output | 2 | pass | 4/4 | 2.5 | 15 | 0 | 4428 |
| qwen4-q4kxl-draft | json-output | 3 | pass | 4/4 | 2.2 | 17 | 0 | 3618 |

</details>
<!-- coding:end -->

- **`pass (time limit)`**: the code was correct, but the agent was still checking it after 40 minutes.
- **`inkling-iq3s-cpu`** is Inkling with a wrong server setting that moved work to the CPU.
  Its times are not valid, but its answers are.
  With this run, Inkling solved 9 of 12.
- **Glimmer** was at the time limit in all runs of the two bugs.
  A shorter limit makes it fail, and a longer one lets it finish.
- **Qwen4** needed 5.5 minutes for a typical task, and Inkling about 12.
  Its average of 9.1 minutes contains one run of 40 minutes.
  In that run its code had an endless loop that filled the memory, and the agent did not find the reason.
- **`qwen4-gsq-q3k-draft`** failed one time.
  In that attempt it wrote 15,762 tokens in only 4 steps, two to three times more than in its other attempts at `large-hunk`.
- **`oxil-inkling`** reads the whole conversation again at each step, so its attempts are very long.
- **`bonsai-q2-draft`** is too slow for this test: 5 of its 9 attempts reached the limit of 20 minutes.
- **`qwen4-q4kxl-draft`** solved all six tasks of its last two runs.
  In the first run, it missed some special file names, and it lost the headers between small changes.
- **The thinking levels are different.** Glimmer and Qwen4 ran with `high`, and Inkling, Caveling and Neutrino-2 with `medium`.
  Qwen4 has no `medium`.
- **Inkling** failed on details.
  Two times its fix worked for the names in the report, but not for all other special names.
  One time it used a full reply of 8,192 tokens for thinking, and changed no code.
- **`inkling-q2kxl`**, the smaller file of Inkling, reached a limit in 5 of its 6 failed runs.
  Three times its context was full, and two times it used a full reply of 8,192 tokens for thinking.
  Its times are a little too long, because other programs used the Mac during this test.
- **Caveling** was close in two of its three failed runs.
  Its fix left a quote character at the end of some special file names.
  One time it used a full reply of 8,192 tokens for thinking, and changed no code.
  A video in the browser made its first run slower, so the 16.5 minutes of that run are too long.
- **Neutrino-2** repeated itself on `file-names`.
  It ran the same command 15, 9 and 5 times, until its context was full.
- The Mac used 15 to 34 GB of swap during these runs, because other apps were open.
  The times can be shorter on a Mac with free memory.

These cells run all three tasks with one model:

```sh {"name":"code-neutrino2"}
bb scripts/evals.clj code neutrino2-draft
```

```sh {"name":"code-inkling"}
bb scripts/evals.clj code inkling-iq3s
```

```sh {"name":"code-qwen4"}
bb scripts/evals.clj code qwen4-iq4xs-draft
```

```sh {"name":"code-ora"}
bb scripts/evals.clj code ora-2.5bpw-draft
```

To repeat a test, add the number of the run: `bb scripts/evals.clj code inkling-iq3s 2`.
The runs have no fixed seed, so each one is different.

<details>
<summary><b>Why you can trust the hidden tests</b></summary>

The agent cannot see the hidden tests in `coding/hidden`.
This cell proves that they fail on the original code and pass with `coding/reference.patch`:

```sh {"name":"check-coding"}
bb scripts/evals.clj check-coding
```

Each result file records the commit of the project, a hash of the tasks and hidden tests, and the version of `pi`.
Compare only results where these are the same.
The hash changed once without a change of the tasks: the limit went from 40 to 20 minutes after Caveling-2-Mini.
The changes that each model made are in `results/coding/*.patch`.

</details>

## What we learned

- **Useful is not the same as able.**
  Glimmer solved every coding task, but needed 24 to 40 minutes for each.
  Qwen4 GSQ-RCO solved 8 of 9, each in less than 8 minutes.
- **Short tasks do not predict agent work.**
  Neutrino-2 passed all short tasks, but got stuck in a loop in a long agent run.
- **Most of the time goes into writing, and most of the text is thinking.**
- **File size does not tell the speed.**
  The number of weights that are active for each token is more important.
- **A quiet Mac is necessary for a speed test.**
  A video in the browser, another model or a closed lid changes the numbers.

See [all learnings](docs/learnings.md), with the numbers.

## Tested and not recommended here

**[Ajax 9B](docs/learnings/ajax-9b.md)** is good at web research in its own app Odysseus (29 of 32 questions), but weak in our other tests.

### Stopped after the sample

These models failed 2 or more of the 4 short tasks, so they got no full test.

| Model | Failed short tasks | Minutes for the four |
|---|---:|---:|
| [Gemma 4 12B](https://huggingface.co/unsloth/gemma-4-12b-it-GGUF), Q4_K_M | 2 of 4 | 7.8 |
| [Ornith 1.0 9B](https://huggingface.co/ornith-ai/Ornith-1.0-9B-GGUF), Q4_K_M | 3 of 4 | 14.0 |

Related article: [How to set up a local coding agent on macOS](https://ikyle.me/blog/2026/how-to-setup-a-local-coding-agent-on-macos).
It uses Gemma 4 with llama.cpp and the agent `pi`.

## Add a model

1. Add `models/<name>.edn` with the downloads, the request settings and the variants.
2. Run `bb scripts/evals.clj setup <name>`, then `bb scripts/evals.clj test <name>`.
3. Run `runme run report`.
4. Add a section to [docs/MODELS.md](docs/MODELS.md).

## License

The code of this project has the [MIT license](LICENSE).
The models are not in this repo, and each one has its own license.
The patch in `loyal/patches` changes [llama.cpp](https://github.com/ggml-org/llama.cpp), which also has the MIT license.
