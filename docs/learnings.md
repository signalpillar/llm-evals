# What we learned

**The goal of this project is to find the local models that are useful in daily work on one Mac.**
It is not a general ranking of models.

> [!IMPORTANT]
> This is a record of what we tried on one laptop, with a few tasks. It is not a benchmark.
> We did not try all settings and use cases, so your result can be different.

> [!TIP]
> A model is useful for coding only if it solves a small task in about 10 minutes.
> Of the models that we tested until 2 January 2027, **Qwen4 35B, GSQ-RCO Q3_K** is the best one by this rule: 8 of 9 tasks, each in less than 8 minutes.

## Stories about one model

| Model | The question |
|---|---|
| [Ajax 9B](learnings/ajax-9b.md) | Is the small model of PewDiePie as good as the hype, on a laptop? |

## Useful is not the same as able

The first version of our coding test had one limit: 40 minutes for each task.
That limit mixed two questions:

1. Can the model solve the task?
2. Is it fast enough, so that we want to work with it?

The same results look very different with a shorter limit.
Each model had 9 attempts:

| Model | In 10 minutes | In 20 minutes | In 40 minutes |
|---|---:|---:|---:|
| **Qwen4 35B, GSQ-RCO Q3_K** | **8** | **8** | not measured |
| **Qwen4 35B, UD-Q4_K_XL** | **7** | **7** | not measured |
| Qwen4 35B, 6-bit, OXIL | 7 | 7 | not measured |
| **Inkling-2-Mini Thinkingless, IQ3_M** | 6 | **8** | not measured |
| **Qwen4 35B, IQ4_XS** | **6** | **6** | 6 |
| **Caveling-2-Mini, IQ3_S** | **6** | **6** | 6 |
| Neutrino-2 | 4 | 4 | 4 |
| Inkling-2-Mini, Q2_K_XL | 3 | 3 | 3 |
| Inkling-2-Mini, IQ3_S | 2 | 6 | 6 |
| Ternary Bonsai 2.5 27B, Q2_0 | 1 | 4 | not measured |
| Inkling-2-Mini, MLX 4-bit, OXIL | 0 | 3 | not measured |
| Glimmer, Ora 2.5-bit | 0 | 0 | **9** |

- **Glimmer solved every task, but never in less than 24 minutes.**
  It is able, but too slow for daily work on this Mac.
- **The Glimmer number for 20 minutes is strict.**
  For one task, its last code change came after 17 to 19 minutes, and then it only tested.
  We did not check whether that code was already correct.
- **No other model with the limit of 40 minutes solved a task after 20 minutes.**
  The time after that was lost: the first 45 attempts, without Caveling, took 11.3 hours, and a limit of 20 minutes saves about 2.6 of them.

### What a solution needs

Our reference solution for all three coding tasks adds about 50 lines.
Without Glimmer, the solved attempts took this long:

| Task | Solved, until Qwen4 UD-Q4_K_XL | Minutes of the solved attempts |
|---|---:|---:|
| `json-output` | 21 of 21 | 2 to 11 |
| `file-names` | 9 of 21 | 5 to 12 |
| `large-hunk` | 11 of 21 | 5 to 16 |

### Decisions

| Decision | Reason |
|---|---|
| The limit for a coding task is 20 minutes, after the Caveling test. | Only Glimmer used more time with success. |
| The results show what a model solves in 10 minutes, and what it solves at all. | The first number says "useful", the second one says "able". |
| Results with the old limit stay. | We can count them again with the shorter limits. |

### Which model to test first

A full test of one model needs 1 to 5 hours, so the order is important.
The time for the four short tasks predicts how long the coding tasks take:

| Model | Minutes for the four short tasks | Average minutes for a coding task | Solved in 10 minutes |
|---|---:|---:|---:|
| Neutrino-2 | 0.9 | 6.9 | 4 of 9 |
| Qwen4 35B, GSQ-RCO Q3_K | 0.7 | 3.7 | **8 of 9** |
| Qwen4 35B, UD-Q4_K_XL | 1.0 | 4.3 | **7 of 9** |
| Qwen4 35B, 6-bit, OXIL | 1.0 | 5.5 | 7 of 9 |
| Inkling-2-Mini Thinkingless, IQ3_M | 1.6 | 9.2 | 6 of 9 |
| Qwen4 35B, IQ4_XS | 1.2 | 9.1 | **6 of 9** |
| Caveling-2-Mini, IQ3_S | 1.9 | 9.2 | **6 of 9** |
| Inkling-2-Mini, IQ3_S | 2.5 | 11.8 | 2 of 9 |
| Inkling-2-Mini, MLX 4-bit, OXIL | 2.5 | 14.1 | 0 of 9 |
| Inkling-2-Mini, Q2_K_XL | 3.1 | 12.5 | 3 of 9 |
| Ternary Bonsai 2.5 27B, Q2_0 | 4.6 | 15.9 | 1 of 9 |
| Glimmer, Ora 2.5-bit | 7.5 | 34.7 | 0 of 9 |

The order is almost the same in both time columns.
Only Neutrino-2 is out of place.
So the `test` command takes a short sample of each model, and tests the most promising one first.

- **The sample decides the order, and it rejects only clear failures.**
  A model that fails 2 or more of the 4 short tasks gets no full test, because several hours for a weak model do not help.
  One failed task can be chance.
  A good sample predicts the time, but not if the code is correct.
- **The short tasks do not show how well a server remembers.**
  Each short task is only one step.
  Inkling in OXIL reads the whole conversation again at each step of an agent, so its coding tasks were much slower than the sample promised.
- **One coding run is too little to judge a model.**
  Caveling solved 1 of 3 tasks in its first run, the same as the weakest model, and then 5 of 6.
  Qwen4 UD-Q4_K_XL solved 1 of 3 and then 6 of 6.

### Open question

`json-output` does not separate the models: almost every model solves it each time.
A harder task in its place can tell us more.

## Where the time goes

In the last coding run of Inkling-2-Mini IQ3_S (36 minutes):

| Activity | Share |
|---|---:|
| Writing text, one token after the other | 87% |
| Reading the prompt, code and command output | 12% |
| Commands and tests | less than 1% |

About two thirds of the written text is thinking.
So the writing speed and the amount of thinking decide the time of an agent.

- **Less thinking is a direct gain.**
  Two models are Inkling-2-Mini, changed to think less.
  Thinkingless solved 8 of 9 tasks, and the original 6 of 9.
  Caveling-2-Mini is Inkling-2-Mini, trained to think less.
  It writes 5% slower, but it solved 6 tasks in 10 minutes, and Inkling only 2.
- **Too much thinking also causes failures.**
  In 7 of its 9 failed attempts, Inkling (both files) filled its context of 32,768 tokens, or used a full answer of 8,192 tokens, before it was done.

## About speed

- File size does not tell the speed.
  The number of weights that are active for each token is more important.
  Glimmer has 27.9 billion weights, and Neutrino-2 has 26.4 billion.
  Neutrino-2 is more than 5 times faster here.
  Its base model, Inkling-2-Mini, does the work of only 5.4 billion weights for each token.
  See [the numbers for all models](MODELS.md#number-of-weights).
- A smaller file of the same model is not always a good trade.
  Inkling-2-Mini Q2_K_XL saves 1.5 GiB and is 5% faster than IQ3_S, but it solved 3 of 9 coding tasks instead of 6.
  The short tasks did not show this difference: both files passed 12 of 12.
- Close other programs during a speed test.
  The same short tasks ran at 15 tokens/s on a busy Mac, and at 21 later.
- A closed runtime is not the main reason for the speed of Neutrino-2.
  Without draft models, Neutrino-2 makes 35 tokens/s, Inkling-2-Mini in llama.cpp 20, and Glimmer 5 to 6.
- A draft model does not always help.
  Inkling-2-Mini has the same speed with and without it.
- A draft model made decoding about 1.5 to 1.8 times faster in these tests.
- Tokens per second is not the time to an answer.
  A model that thinks less can finish earlier at the same speed.
- Agents and long documents need fast prompt processing.
  Here the speeds go from 73 to more than 1,300 tokens/s.

## About measurement

- Low Power Mode made Minico about two times slower.
  The script refuses to measure in this mode.
- Keep the Mac awake.
  With a closed lid and no external display, macOS sleeps, and in between it runs at less than half the speed.
- The Mac gets slower during long runs.
  One benchmark gave the opposite order of three models when it had no pauses.
- The same seed gives the same text.
  Two runs with one seed are one sample.
- Draft models are very fast on text that repeats.
  A model in a loop gets a high speed and a wrong answer.
- Some servers do not send the thinking text.
  Then the client can measure only the total time.
- A wrong server setting can look like a slow model.
  `--flash-attn on` moved a part of Inkling to the CPU and more than halved its speed.
  High CPU use of the server showed it.
- One agent run for each task is not enough.
  Inkling solved 3 of 3 tasks in one run, and 1 of 3 in the next.
- More speed did not give better agent work.
  Neutrino-2 was 5 times faster than Glimmer for each task, and solved less than half of them.
- Short tasks do not predict agent work.
  Neutrino-2 passed all short tasks, but got stuck in a loop in a long agent run.
- Check that a failure comes from the model.
  In our first coding run each task failed, because the agent itself did not start.
- Read the answers that fail.
  Some failures are a wrong answer, and others are only a token limit.
- Other programs use the GPU too.
  During a video in the browser, Caveling-2-Mini wrote 10 tokens/s, and about 14 after the browser was closed.
- Two large models do not fit in the memory at the same time.
  The GPU then stops with an error, and a test script can count that as a wrong answer.
