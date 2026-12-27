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
