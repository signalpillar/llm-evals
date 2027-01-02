---
shell: bash
---

# Notes for each model

The results of all models are in the [README](../README.md#results).
You can run the cells of this page from the project folder, for example `runme run compare-minico`.

| Model | Size | Engine | License |
|---|---:|---|---|
| [Muse Glimmer 1.5 30B](#muse-glimmer-15-30b) | 14.6 GiB | llama.cpp, oxinfer | Apache 2.0 |
| [Glimmer, Ora quantization](#muse-glimmer-15-30b-ora-quantization) | 8.3 or 10.0 GiB | llama.cpp | Apache 2.0 |
| [Gemma 4 E4B](#gemma-4-e4b-on-the-apple-neural-engine) | 3.7 GiB | LiteRT-LM | Apache 2.0 |
| [Neutrino-2 26.4B](#neutrino-2-264b) | 4.5 GiB | its own, in a sandbox | limits for companies |
| [Qwen4 35B](#qwen4-35b-iq4_xs) | 19.1 or 23.4 GiB, and 10.7 GiB on the SSD | llama.cpp | Apache 2.0 |
| [Inkling-2-Mini 26.4B](#inkling-2-mini-264b-iq3_s) | 10.6 or 9.1 GiB | llama.cpp | Apache 2.0 |
| [Caveling-2-Mini 26.4B](#caveling-2-mini-264b-iq3_s) | 10.8 GiB | llama.cpp | Apache 2.0 |
| [Qwen4 35B, GSQ-RCO](#qwen4-35b-gsq-rco-q3_k) | 15.5 GiB, and 10.7 GiB on the SSD | llama.cpp | Apache 2.0 |
| [Inkling-2-Mini Thinkingless](#inkling-2-mini-thinkingless-iq3_m) | 12.1 GiB | llama.cpp | Apache 2.0 |
| [Ternary Bonsai 2.5 27B](#ternary-bonsai-25-27b-q2_0) | 7.4 GiB | llama.cpp | Apache 2.0 |
| [Two models in OXIL](#models-in-oxil) | 45.3 and 16.1 GiB | OXIL, in a sandbox | Apache 2.0 |
| [Ajax 9B](#ajax-9b-q4_k_m) | 5.4 GiB | llama.cpp | Apache 2.0 |
| [Loyal 6GB](#loyal-6gb) | 5.7 GiB | patched llama.cpp | Apache 2.0 |
| [Minico M2.1 1.7B](#minico-m21-17b) | 1.0 or 1.3 GiB | llama.cpp | limits for companies |

### Inputs

| Model | Text | Images | File for images |
|---|:---:|:---:|---|
| Glimmer, Ora 2.5-bit | ✅ | ✅ | `mmproj-Muse-Glimmer-1.5-30B-INT4.gguf`, 1.6 GiB |
| Glimmer, other files | ✅ | not tested | the same file |
| Gemma 4 E4B | ✅ | ✅ | part of the model file |
| Qwen4 35B, IQ4_XS | ✅ | ✅ | `mmproj-BF16.gguf`, 0.8 GiB |
| Qwen4 35B, UD-Q4_K_XL | ✅ | not enough memory here | the same file |
| Inkling-2-Mini, IQ3_S | ✅ | ✅ | `mmproj-Inkling-2-Mini-BF16.gguf`, 0.6 GiB |
| Caveling-2-Mini, IQ3_S | ✅ | ✅ | `mmproj-Caveling-2-Mini-BF16.gguf` |
| Neutrino-2 | ✅ | no | - |
| Loyal 6GB | ✅ | no | - |
| Minico M2.1 | ✅ | no | - |

Some of these models also read audio or video, but this project does not test that.

### Number of weights

The weights that work on each token decide the speed more than the total number.

| Model | Weights in total | Work for each token | Bits per weight |
|---|---:|---:|---:|
| Muse Glimmer 1.5 30B, Q4_K | 27.9 billion | all | 4.5 |
| Glimmer, Ora 3.1-bit | 27.9 billion | all | 3.1 |
| Glimmer, Ora 2.5-bit | 27.9 billion | all | 2.5 |
| Loyal 6GB | 26.9 billion | all | 1.8 |
| Inkling-2-Mini, IQ3_S | 26.4 billion | **5.4 billion** | 3.5 |
| Caveling-2-Mini, IQ3_S | 26.4 billion | **5.4 billion** | 3.5 |
| Inkling-2-Mini, Q2_K_XL | 26.4 billion | **5.4 billion** | 3.0 |
| Neutrino-2 | 26.4 billion | **5.4 billion** | about 1.5 |
| Gemma 4 E4B | 8.0 billion | - | - |
| Minico M2.1, Q6_K | 1.7 billion | all | 6.6 |

- **Inkling-2-Mini and Neutrino-2** use 3.4 billion different weights for each token.
  The middle layers run three times, so the work is the same as for 5.4 billion.
  This is the number of the [base model card](https://huggingface.co/thinkingmachines/Inkling-2-Mini), and we assume it for Neutrino-2 too.
- **Gemma 4 E4B**: the total is from the original model, with its image and audio parts.
  "E4B" means an effective size of about 4 billion.
- **Qwen4 35B** is not in this table.
  Its name states 35 billion weights, with 3 billion active for each token.
- The other totals are counted from the model files.

## Muse Glimmer 1.5 30B

[Model card](https://huggingface.co/meta-models/Muse-Glimmer-1.5-30B-GGUF).
Settings: `models/glimmer.edn`.

- It passed all four tasks on llama.cpp and on oxinfer.
- Without the draft model, both engines decode at the same speed.
- The DFlash-2 draft model makes decoding 1.5 to 1.6 times faster.
- oxinfer processed the long prompt 14% to 27% faster than llama.cpp.

```sh {"name":"compare-glimmer"}
bb scripts/evals.clj compare glimmer
```

## Muse Glimmer 1.5 30B, Ora quantization

[Model card](https://huggingface.co/oracomputing/Muse-Glimmer-1.5-30B-Ora-GGUF).
Settings: `models/glimmer-ora.edn`.
It uses the draft model of Meta.

- The files are 4.6 GiB (3.1 bits) and 6.3 GiB (2.5 bits) smaller than the Q4_K file.
- With the draft model, the 2.5-bit file passed all 12 runs, the same as the Q4_K file.
- The 3.1-bit file passed 11 of 12 runs.
  With seed 42 it listed log entries in a loop until the token limit.
- `llama-bench` on AC power with pauses gives 10.3 tokens/s for 2.5 bits, 9.1 for 3.1 bits and 8.0 for Q4_K.
  Without pauses, the order was the opposite, because the Mac gets slower during long runs.
- With the draft model, the three files have almost the same speed.
- In the [coding test](../README.md#coding-test), the 2.5-bit file solved 9 of 9 tasks, in about 35 minutes for each.

```sh {"name":"compare-glimmer-ora"}
bb scripts/evals.clj compare glimmer-ora
```

## Gemma 4 E4B on the Apple Neural Engine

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

## Neutrino-2 26.4B

[Model card](https://huggingface.co/FermionResearch/Neutrino-2).
Settings: `models/neutrino2.edn`.
The license is free for personal use and research.
Larger companies need a paid license.

It is a compressed Inkling-2-Mini, a mixture-of-experts model.
Each layer has 128 experts, and 8 of them work on each token.
The middle 12 of its 24 layers run three times with the same weights.

The model runs only in its own runtime, and a part of that runtime is a closed binary.
Thus it runs in the macOS sandbox `engines/neutrino.sb`:

```mermaid
flowchart LR
    subgraph SB["macOS sandbox"]
        N["Neutrino-2 runtime"]
    end
    App["Your chat app"] <-->|local port only| N
    W[("Two weight files")] -->|read| N
    N <-->|read and write| H[("engines/neutrino-home")]
    N -. blocked .-x I["Internet"]
    N -. blocked .-x F["Your files and keys"]
```

- It can read its runtime and its two weight files, but no other user files.
- It can write only in `engines/neutrino-home` and the system temp folders.
- It has no network, except its server on this Mac.

It passed all 12 runs with the draft model, and all four tasks without it.
In the [coding test](../README.md#coding-test) it solved 4 of 9 tasks, in about 7 minutes for each.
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

## Inkling-2-Mini 26.4B, IQ3_S

[Model card](https://huggingface.co/ISTA-DASLab/Inkling-2-Mini-GSQ-RCO-GGUF).
Settings: `models/inkling.edn`.
It is the base model of Neutrino-2, and it runs in the normal llama.cpp without a sandbox.

- It passed all 12 short runs, and also all four tasks with its draft model.
- `llama-bench` gives 26 tokens/s on a rested Mac, and 20 after some minutes of continuous work.
- Its draft model gives no gain on this Mac: about the same speed for code, and slower for prose.
- Do not start it with `--flash-attn on`.
  This setting moves work to the CPU: 7 tokens/s for a long prompt, and 18 with the automatic setting.
- In the [coding test](../README.md#coding-test) it solved 6 of 9 tasks, in about 12 minutes for each.

```sh {"name":"compare-inkling"}
bb scripts/evals.clj compare inkling
```

### The smaller file, Q2_K_XL

Settings: `models/inkling-q2.edn`.
**Use IQ3_S instead, if you have 1.5 GiB more memory.**

| | IQ3_S | Q2_K_XL |
|---|---:|---:|
| Size | 10.6 GiB | 9.1 GiB |
| Short tasks | 12 of 12 | 12 of 12 |
| Coding test | **6 of 9** | 3 of 9 |
| `llama-bench`, writing | 27.8 tokens/s | 29.2 tokens/s |
| `llama-bench`, reading | 271 tokens/s | 274 tokens/s |
| Output tokens for the four short tasks | 2,770 | 3,744 |

The speeds are averages of three measurements, with the two files in turns and pauses between them.

```sh {"name":"compare-inkling-q2"}
bb scripts/evals.clj compare inkling-q2
```

## Caveling-2-Mini 26.4B, IQ3_S

[Model card](https://huggingface.co/caveman-so/caveling-2-mini-GSQ-RCO-GGUF).
Settings: `models/caveling.edn`.
It is Inkling-2-Mini, trained to think less.
**Use it instead of Inkling-2-Mini IQ3_S for an agent: it solved the same number of tasks in less time.**

| | Caveling-2-Mini | Inkling-2-Mini |
|---|---:|---:|
| Short tasks | 12 of 12 | 12 of 12 |
| Output tokens for the four short tasks | **2,129** | 2,770 |
| Coding test, solved at all | 6 of 9 | 6 of 9 |
| Coding test, solved in 10 minutes | **6 of 9** | 2 of 9 |
| Average minutes for a coding task | **9.2** | 11.8 |
| `llama-bench`, writing | 26.0 tokens/s | 27.5 tokens/s |
| `llama-bench`, reading | 272 tokens/s | 269 tokens/s |

The speeds are averages of three measurements, with the two models in turns and pauses between them.
So the shorter times come from less text, not from a higher speed.

```sh {"name":"compare-caveling"}
bb scripts/evals.clj compare caveling
```

## Qwen4 35B, IQ4_XS

[Model files](https://huggingface.co/unsloth/Qwen4-35B-A3B-GGUF), Unsloth Dynamic 3.5.
Settings: `models/qwen4.edn`.
It is a mixture-of-experts model, with 3 billion active weights for each token.

The model has two files.
The first one (19.1 GiB) must be in memory.
The second one (10.7 GiB) is a lookup table that stays on the SSD, and llama.cpp reads only the rows that it needs.

- It passed 11 of 12 short runs.
  One answer to the code task had a syntax error.
- It passed all four tasks without its draft model.
- It reads images.
  They need the file `mmproj-BF16.gguf` (0.8 GiB), and only the `serve` command loads it.
  If you installed Qwen4 before 1 January 2027, run `bb scripts/evals.clj setup qwen4` again to get this file.
- The draft model is a part of the main file.
  With it, the short tasks ran at 30 tokens/s, and without it at 23.
- In the [coding test](../README.md#coding-test) it solved 6 of 9 tasks, and a typical task needed 5.5 minutes.

```sh {"name":"compare-qwen4"}
bb scripts/evals.clj compare qwen4
```

### The larger file, UD-Q4_K_XL

Settings: `models/qwen4-q4kxl.edn`.
**Use the [GSQ-RCO file](#qwen4-35b-gsq-rco-q3_k) instead.** It is smaller, faster and reads images.
It needs 23.4 GiB of memory, and macOS gives the GPU at most about 25 GiB on a Mac with 32 GB.

| | UD-Q4_K_XL | IQ4_XS |
|---|---:|---:|
| Size in memory | 23.4 GiB | 19.1 GiB |
| Images | not enough GPU memory | 3 of 3 |
| Short tasks | 12 of 12 | 11 of 12 |
| Speed of the short tasks | 37 tokens/s | 30 tokens/s |
| Coding test, solved in 10 minutes | **7 of 9** | 6 of 9 |
| Average minutes for a coding task | **4.3** | 9.1, with one run of 40 |

The two files were not measured in turns, so the difference in speed is not certain.
One more solved task of 9 can also be chance.

```sh {"name":"compare-qwen4-q4kxl"}
bb scripts/evals.clj compare qwen4-q4kxl
```

## Qwen4 35B, GSQ-RCO Q3_K

[Model card](https://huggingface.co/ISTA-DASLab/Qwen4-35B-A3B-GSQ-RCO-GGUF).
Settings: `models/qwen4-gsq.edn`.
**This is the recommended model for code, images and general questions.**

| | GSQ-RCO Q3_K | UD-Q4_K_XL | IQ4_XS |
|---|---:|---:|---:|
| Model file in memory | **15.5 GiB** | 23.4 GiB | 19.1 GiB |
| Short tasks | 12 of 12 | 12 of 12 | 11 of 12 |
| Speed of the short tasks | **51 tokens/s** | 37 tokens/s | 30 tokens/s |
| Images | 3 of 3 | not enough GPU memory | 3 of 3 |
| Coding test, solved in 10 minutes | **8 of 9** | 7 of 9 | 6 of 9 |
| Average minutes for a coding task | **3.7** | 4.3 | 9.1, with one run of 40 |

The three files were not measured in turns, so a part of the difference in speed can come from the state of the Mac.
One more solved task of 9 can be chance.
The lookup table on the SSD is the file of Unsloth. The makers offer their own one, which is larger.

```sh {"name":"compare-qwen4-gsq"}
bb scripts/evals.clj compare qwen4-gsq
```

## Inkling-2-Mini Thinkingless, IQ3_M

[Model card](https://huggingface.co/Ash-Eriga/Inkling-2-Mini-Thinkingless-GGUF).
Settings: `models/inkling-thinkingless.edn`.
Its maker changed the weights of Inkling-2-Mini without training, so that it thinks less.

- It passed all 12 short tasks and the 3 image runs.
- It solved 8 of 9 coding tasks, 6 of them in 10 minutes.
  Inkling-2-Mini IQ3_S solved 6 and 2, and Caveling-2-Mini 6 and 6.
- It needs 2,086 tokens for the four short tasks, and Inkling-2-Mini IQ3_S 2,770.

```sh {"name":"compare-inkling-thinkingless"}
bb scripts/evals.clj compare inkling-thinkingless
```

## Ternary Bonsai 2.5 27B, Q2_0

[Model card](https://huggingface.co/prism-ml/Ternary-Bonsai-2.5-27B-GGUF).
Settings: `models/bonsai.edn`.
Each weight has one of three values: -1, 0 or 1.

- It passed all 12 short tasks and the 3 image runs, with a file of only 7.4 GiB.
- It writes 15 tokens/s, so it is too slow for an agent: 1 of 9 coding tasks in 10 minutes, and 4 of 9 in 20.
- The makers also have faster files for their own version of llama.cpp. This project did not test them.

```sh {"name":"compare-bonsai"}
bb scripts/evals.clj compare bonsai
```

## Models in OXIL

[OXIL](https://github.com/zach0028/oxil) is an open engine for Apple Silicon.
It runs on the GPU.
Its HYPREX function keeps only a part of the model in memory and reads the rest from the SSD.
OXIL is a prebuilt program from a young project, so it runs in a sandbox (`engines/oxil.sb`).

| | Qwen4 35B, 6-bit | Inkling-2-Mini, MLX 4-bit |
|---|---:|---:|
| Settings | `models/oxil-qwen4.edn` | `models/oxil-inkling.edn` |
| Size | 45.3 GiB, larger than the memory | 16.1 GiB |
| Short tasks | 10 of 12 | 12 of 12 |
| Speed of the short tasks | 39 tokens/s | 27 tokens/s |
| Coding test, solved in 10 minutes | 7 of 9 | 0 of 9 |
| Coding test, solved at all | 7 of 9 | 3 of 9 |
| Average minutes for a coding task | 5.5 | 14.1 |

- **HYPREX works:** a model of 45 GiB runs at a useful speed on a Mac with 32 GB.
  It needs `--hyprex-budget-gb`. Without it, the model filled the memory limit and each request failed.
- **Less compression did not give a better result.**
  The Qwen4 files in llama.cpp are smaller, faster and solved the same number of tasks or more.
- **Inkling in OXIL keeps no text between the steps of an agent.**
  In one coding task it read 257,000 tokens again. Caveling in llama.cpp read 11,500 new tokens for the same task.
- OXIL cannot read images together with HYPREX.

```sh {"name":"compare-oxil"}
bb scripts/evals.clj compare oxil-qwen4 oxil-inkling
```

## Ajax 9B, Q4_K_M

[Model card](https://huggingface.co/pewdsiepie/Ajax-9B-GGUF).
Settings: `models/ajax.edn`, and `models/qwen35-9b.edn` for the model that it was made from.
It passed 6 of 12 short tasks, solved 2 of 9 coding tasks, and answered 29 of 32 research questions in Odysseus.
See [the full story](learnings/ajax-9b.md).

## Loyal 6GB

[Model card](https://huggingface.co/LoyalAI/loyal-6gb).
Settings: `models/loyal.edn`.
It is a 27B model with ternary weights (6.2 GB), based on Qwen 3.8 27B.
All its files are in the folder `loyal/`.

It needs its own patched llama.cpp:

- The file stores its weights in a rotated (Hadamard) form, with the metadata key `prism.hadamard.sign_mode = explicit-post`.
  Stock llama.cpp, Ollama, LM Studio, Unsloth and oxinfer 0.0.53 cannot load it.
- LoyalAI ships a llama.cpp patch in its model repo, with fast `TQ1_0` kernels for CUDA only.
- `loyal/patches/metal-tq1_0.patch` adds these kernels for the Apple GPU.

This cell gets the model and the patch, and builds the patched llama.cpp in `loyal/llama.cpp`.

```sh {"name":"setup-loyal"}
bb scripts/evals.clj setup loyal
```

This cell compares the new Metal kernels with the CPU.

```sh {"name":"loyal-test-metal"}
bb loyal/scripts/loyal.clj test-metal
```

Measured with `llama-bench`, on AC power, with other apps open:

| Variant | Prompt length | Prompt (tokens/s) | Decode (tokens/s) |
|---|---:|---:|---:|
| LoyalAI patch only (`TQ1_0` math on the CPU) | 64 | 11 - 12 | 2.8 - 4.0 |
| With the Metal patch | 64 | 94 | 14 - 15 |
| With the Metal patch | 512 | 130 | 11.5 |
| Repacked as `TQ2_0` with `loyal/scripts/repack_tq2.py` | 512 | 105 | 9.4 |

The Metal patch is correct in these checks:

- `loyal-test-metal` passes for all `TQ1_0` cases.
- The original file and a lossless `TQ2_0` repack gave the same 120 tokens at temperature 0.
- The full `MUL_MAT_ID` test of llama.cpp has 3 failures in `f32` cases, with and without the patch.

Results in the short tasks:

- It passed logic, long-log and tool.
- It failed code: it used all 6,000 tokens for reasoning and gave no answer.

```sh {"name":"compare-loyal"}
bb scripts/evals.clj compare loyal
```

## Minico M2.1 1.7B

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
