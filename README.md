---
shell: bash
---

# Muse Glimmer 1.5 on a base M5 Mac

This experiment runs [Muse Glimmer 1.5 30B](https://huggingface.co/meta-models/Muse-Glimmer-1.5-30B-GGUF) with llama.cpp and compares it with Loyal 6GB.
Published speeds are for M5 Pro, M5 Max and M5 Ultra.
The question is whether the model is usable on a base M5 with 34 GB RAM.

## Prerequisites

- macOS on Apple Silicon, 32 GB RAM or more, and 20 GB of free disk space.
- `git`, `cmake`, `python3` and the Xcode command line tools.
- `uv`, to run the `hf` CLI through `uvx`.
- [Babashka](https://babashka.org) (`bb`) and [runme](https://runme.dev).
- For the comparison: `~/proj/loyal-6gb`, with its `setup` cell complete.

To see all cells, run `runme list`.
To run one cell, run `runme run <name>`.

## Full setup

This cell runs all setup steps in sequence.
Each step is safe to run again.

```sh {"name":"setup"}
bb scripts/glimmer.clj setup
```

## Steps

### 1. Check the tools

```sh {"name":"check-tools"}
bb scripts/glimmer.clj check-tools
```

### 2. Get llama.cpp

This step clones llama.cpp at the release tag in `config.edn`.
Muse Glimmer 1.5 needs a build from 18 December 2026 or later.

```sh {"name":"clone-llama"}
bb scripts/glimmer.clj clone-llama
```

### 3. Build llama-server

```sh {"name":"build-llama"}
bb scripts/glimmer.clj build-llama
```

### 4. Get the models

This step downloads the 4-bit model (14.6 GiB) and the DFlash-2 draft model (1.75 GiB).

```sh {"name":"fetch-models"}
bb scripts/glimmer.clj fetch-models
```

## Compare

This cell runs the same four tasks on each variant, one server at a time.
It writes one file for each variant to `results/`.
To run one variant, add its id: `bb scripts/glimmer.clj compare glimmer-oxinfer`.

```sh {"name":"compare"}
bb scripts/glimmer.clj compare
```

| Task | Check |
|---|---|
| `logic` | The answer contains the correct number. |
| `code` | The Python function passes tests in a sandbox without network and file writes. |
| `long-log` | The model finds one entry in a log of 150 lines (approximately 6,000 tokens). |
| `tool` | The model calls the `web_fetch` tool with the correct URL. |

The client measures speed in the same way for each engine.
The time to the first token includes the prompt processing.

## Results

This cell prints the results table from the files in `results/`.

```sh {"name":"report"}
bb scripts/glimmer.clj report
```

| Variant | Passed | Decode (tokens/s) | Prompt, long-log (tokens/s) | Output tokens | Total time (min) |
|---|---:|---:|---:|---:|---:|
| glimmer-llamacpp | 4 of 4 | 4.9 | 73 | 4860 | 17.9 |
| glimmer-llamacpp-draft | 4 of 4 | 7.9 | 73 | 5315 | 12.5 |
| glimmer-oxinfer | 4 of 4 | 5.0 | 93 | 5219 | 18.5 |
| glimmer-oxinfer-draft | 4 of 4 | 7.3 | 84 | 5388 | 13.3 |
| loyal-llamacpp | 3 of 4 | 9.2 | 100 | 7451 | 14.6 |

Conditions, 27 December 2026: base M5, 34 GB RAM, AC power, Low Power Mode off.
Other apps were open, and approximately 20 GB of swap was in use.
Each task ran once, so small differences between variants are not significant.

- Glimmer passed all four tasks on both engines.
- Loyal 6GB failed `code`: it used all 6,000 tokens for reasoning and gave no answer.
- Without the draft model, llama.cpp and oxinfer decode at the same speed.
- The draft model makes decoding 1.5 to 1.6 times faster.
  The gain depends on the task: from 1.1 times (`code`, oxinfer) to 3.3 times (`tool`, llama.cpp).
- oxinfer processed the long prompt 14% to 27% faster than llama.cpp.
- The speeds are lower than this Mac can reach.
  Loyal decoded at 9 tokens/s here, and at 11 to 15 tokens/s in an earlier benchmark with less load.

## Use the model

This cell starts the variant from `:serve` in `config.edn` in the foreground.
The API is at http://127.0.0.1:8080/v1.
To stop the server, push `Ctrl-C`.

```sh {"name":"serve"}
bb scripts/glimmer.clj serve
```
