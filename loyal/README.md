---
shell: bash
---

# Loyal 6GB on Apple Silicon

This runbook builds a patched llama.cpp and runs the [LoyalAI/loyal-6gb](https://huggingface.co/LoyalAI/loyal-6gb) model.
The model is a 27B ternary GGUF (6.2 GB), based on Qwen 3.8 27B.

## Why a patched llama.cpp

The GGUF stores its ternary weights in a rotated (Hadamard) basis.
The runtime must apply the matching transform when it loads the weights.
The metadata key `prism.hadamard.sign_mode = explicit-post` selects this transform.

These runtimes do not support it:

- Stock llama.cpp (Homebrew `llama-server`), Ollama, LM Studio and Unsloth.app.
- oxinfer 0.0.53, which stops with `unsupported prism.hadamard.sign_mode "explicit-post"`.

LoyalAI ships a llama.cpp base commit and a patch in the `runtime/` folder of the model repo.
This runbook uses them.

The LoyalAI patch adds fast `TQ1_0` kernels for CUDA only.
`patches/metal-tq1_0.patch` in this repo adds `TQ1_0` kernels to the Metal backend, so the model runs on the Apple GPU.

## Prerequisites

- macOS on Apple Silicon.
- `git`, `cmake`, `curl` and the Xcode command line tools.
  Full Xcode is not necessary, because llama.cpp compiles its Metal shaders at run time.
- `uv`, to run the `hf` CLI through `uvx`.
- [Babashka](https://babashka.org) (`bb`), to run `scripts/loyal.clj`.
- [runme](https://runme.dev), to run the cells of this file (`brew install runme`).

To see all cells, run `runme list` in this folder.
To run one cell, run `runme run <name>`.
Each cell calls `bb scripts/loyal.clj <command>`.
You can also run these commands directly.

## Layout

| Path | Content |
|---|---|
| `config.edn` | Settings: model repo, server ports, sampling, benchmark matrix. |
| `scripts/loyal.clj` | Babashka script with one command for each step. |
| `patches/metal-tq1_0.patch` | Metal kernels for the `TQ1_0` weight type. |
| `scripts/repack_tq2.py` | Optional: repacks the model as `TQ2_0`, to check the Metal kernels. |
| `runtime/` | LoyalAI base commit file and patch, from the model repo. |
| `model/loyal-6gb.gguf` | Symlink to the GGUF in the Hugging Face cache. |
| `llama.cpp/` | Patched llama.cpp checkout and its `build/` folder. |
| `logs/` | Server logs. |

## Full setup

This cell runs all setup steps in sequence.
Each step is safe to run again.

```sh {"name":"setup"}
bb scripts/loyal.clj setup
```

## Steps

### 1. Check the tools

```sh {"name":"check-tools"}
bb scripts/loyal.clj check-tools
```

### 2. Get the runtime files

This step downloads the base commit file and the patch from the model repo.

```sh {"name":"fetch-runtime"}
bb scripts/loyal.clj fetch-runtime
```

### 3. Link the model

This step gets the GGUF path from the Hugging Face cache and links it into `model/`.
If the GGUF is not in the cache, `hf` downloads it (6.2 GB).

```sh {"name":"link-model"}
bb scripts/loyal.clj link-model
```

### 4. Clone llama.cpp at the base commit

```sh {"name":"clone-llama"}
bb scripts/loyal.clj clone-llama
```

### 5. Apply the patches

This step applies the LoyalAI patch and the Metal patch.
If a patch is already applied, the step does not apply it again.

```sh {"name":"patch-llama"}
bb scripts/loyal.clj patch-llama
```

### 6. Build llama-server

```sh {"name":"build-llama"}
bb scripts/loyal.clj build-llama
```

### 7. Test the Metal kernels (optional)

This step compares the Metal `TQ1_0` kernels with the CPU implementation.

```sh {"name":"test-metal"}
bb scripts/loyal.clj test-metal
```

## Run

### Smoke test

This cell starts the server, sends one chat request, prints the answer and the speed, and stops the server.

```sh {"name":"smoke-test"}
bb scripts/loyal.clj smoke
```

To try other settings, add key-value pairs.
Example: `bb scripts/loyal.clj smoke gpu-layers 0 threads 4`.

### Benchmark

This cell runs the smoke test for each setting in the `:bench` list of `config.edn`.

```sh {"name":"bench"}
bb scripts/loyal.clj bench
```

### Serve

This cell starts the server in the foreground with the sampling settings from the model card.
To chat, open http://127.0.0.1:8080.
The OpenAI-compatible API is at http://127.0.0.1:8080/v1.
To stop the server, push `Ctrl-C`.

```sh {"name":"serve"}
bb scripts/loyal.clj serve
```

## Performance

Measured with `llama-bench` on an Apple M5 (34 GB RAM), on AC power, with other apps open.

| Variant | Prompt length | Prompt (tokens/s) | Decode (tokens/s) |
|---|---:|---:|---:|
| LoyalAI patch only (`TQ1_0` math on the CPU) | 64 | 11 - 12 | 2.8 - 4.0 |
| With the Metal patch | 64 | 94 | 14 - 15 |
| With the Metal patch | 512 | 130 | 11.5 |
| Repacked as `TQ2_0` | 512 | 105 | 9.4 |

Connect the Mac to power and set Low Power Mode to off.
On battery in Low Power Mode, decoding decreased to 4 tokens/s.

### How the Metal patch was checked

- `test-metal` passes for all `TQ1_0` cases.
- The original model and a lossless `TQ2_0` repack gave the same 120 tokens at temperature 0.
  The largest log-probability difference was 0.0002.
- The full `MUL_MAT_ID` test of llama.cpp has 3 failures in `f32` cases.
  They also occur without the Metal patch.

## Notes

- The weights use 6.2 GB of RAM.
  The KV cache grows with `:ctx-size`.
  The model supports a 262K context, but start at 32K and increase it if memory allows.
- For tool-call conversations, the model card recommends a presence penalty of 1.5.
  If the model changes names, IDs or code that it must repeat exactly, decrease it toward 0.
- The patch shows what `explicit-post` does.
  Use it as a reference to add support to oxinfer.
