# I tested PewDiePie's Ajax 9B on my MacBook Air

PewDiePie released [Ajax 9B](https://huggingface.co/pewdsiepie/Ajax-9B), a small open AI model for web search and agent work.
There is a lot of hype around it, so I ran it on my own laptop and measured it.

> [!IMPORTANT]
> **This is a record of what I tried, not a benchmark.**
> I tested on one device, my own laptop, with a few tasks that matter to me.
> I did not try all settings, model versions or use cases.
> On your computer and with your tasks, the result can be different.
> The scripts, settings and answers are public, so you can repeat the test.
> You will not get exactly the same answers, because the models answer a little differently each time.

**The short version**

- **In its own app, Ajax is good:** it answered 29 of 32 web research questions correctly. The model that it was made from got 23.
- **Outside of that app it is weak:** it passed 6 of 12 short tasks.
- **It is not a coding model:** it solved 2 of 9 tasks, and each one took the full 20 minutes.
- **I keep Qwen4 35B on my laptop.** It got 28 of 32 in the same app, almost three times faster, and it can code.

## The setup

| | |
|---|---|
| Laptop | MacBook Air with a base M5 and 32 GB of memory |
| Model | Ajax 9B, 4-bit (`Q4_K_M`), 5.8 GB, with its adapter |
| Engine | llama.cpp on the GPU, with the settings from the model page |
| Speed | about 29 tokens per second |
| For comparison | Qwen4 35B (`GSQ-RCO Q3_K`), the best model that I found for this laptop so far |

The comparison is not a fair fight on size: the Qwen4 file is almost three times larger.
It is fair for my question, which is simple: which model do I keep on this laptop?

Ajax is a fine-tune of Qwen 3.5 9B, trained for one app, [Odysseus](https://github.com/odysseus-dev/odysseus).
**Its makers say that they do not recommend it in other apps.**
So I tested it twice: first like every other model, then in its own app.

## Test 1: like every other model

### Four short tasks, three times each

| Task | Ajax 9B | Qwen4 35B |
|---|---:|---:|
| A number question | 0 of 3 | 3 of 3 |
| Write a small Python function | 0 of 3 | 3 of 3 |
| Find one entry in a long log | **3 of 3** | 3 of 3 |
| Call a tool | **3 of 3** | 3 of 3 |
| Read the total on a photo of a receipt | **3 of 3** | 3 of 3 |
| Time for the four text tasks | 6.2 min | 0.7 min |

The number question was: how many integers from 1 to 1000 are divisible by 3 or 5, but not by 7?
Ajax had the right method, but it checked itself again and again until it reached my limit of 6,000 tokens.
It never gave an answer.
Qwen4 needed about 800 tokens.

The Python function had to read a duration, so that `1h30m` becomes 5400 seconds, and refuse everything else.
All three answers looked fine, and all three were wrong in a different way:

| Attempt | What went wrong |
|---|---|
| 1 | Correct for good input, but it also accepts `-5s` and returns 5 |
| 2 | `1h30m` becomes 34,584 seconds |
| 3 | It refuses every input, also `45s` |

### Real changes in a real project

Here the model works as an agent in a small Python project of mine.
It reads the code, changes it and runs the tests.
Then hidden tests check the result.
There are three tasks, each one runs three times, and the limit is 20 minutes.

| | Ajax 9B | Qwen4 35B |
|---|---:|---:|
| Solved | 2 of 9 | 8 of 9 |
| Solved in 10 minutes | 0 of 9 | 8 of 9 |
| Average time for a task | 18.2 min | 3.7 min |

Ajax was busy, but it did not get far: it took 26 to 67 steps for each task, and Qwen4 took 4 to 24.
In 2 of 3 attempts at the hardest task, its change also broke tests of the project that worked before.

## Test 2: in its own app

Then I ran Ajax the way its makers want it: in Odysseus 1.0.9, with their prompts, their web search and their small router model that picks the tools.
Odysseus ran in Docker, and the model ran on my GPU.

I asked 16 questions, two times each.
The facts are recent or hard to know, so a model must search the web.
For example: "How many active parameters does River-1-Base have?"
Some questions need two pages and a small calculation, and one is a trap: it asks for a score that does not exist.

I also added **Qwen3.5 9B**, the model that Ajax was made from.
It shows what the training changed.

| | Ajax 9B | Qwen3.5 9B | Qwen4 35B |
|---|---:|---:|---:|
| Correct, first round | 14 of 16 | 12 of 16 | 12 of 16 |
| Correct, second round | 15 of 16 | 11 of 16 | 16 of 16 |
| **Correct in total** | **29 of 32** | 23 of 32 | 28 of 32 |
| Average time for a question | 1.4 min | 0.9 min | **0.5 min** |

**This is a different Ajax.**
It searched, opened the right pages and usually answered in one or two sentences.
It did not fall for the trap question, and the other two models did not either.

Its base model sometimes stopped too early, after one search.
It never found how much the CD sales of Maxell grew, and Ajax found it in one of two tries, after opening more pages.

Ajax is not perfect.
When it did not find the router question in its second try, it guessed: "the router is built on the Llama-3-8B (or similar) base model, and it offers 6 tools".
The router is its own helper model, and both facts are wrong.

Three failures had a technical cause: one model request of Ajax failed, and the search engines blocked Qwen4 two times because of a rate limit.
I counted all three as failed.

## What I think

**The hype is half right.**
Ajax shows that a small model can become good at one job, in one app, on a normal laptop.
It beat the model that it was made from, and it kept up with a model that is almost three times larger.
But the difference to its base model is 6 answers of 32, so a part of it can be chance.

It is not a small model for everything.
Outside of Odysseus it failed simple tasks, and its makers say that themselves.

- **Use Ajax** if you want web research in Odysseus and have little memory for a model.
- **Use something else** for code, or for any other app.

For me, Qwen4 35B stays: about as many correct answers, faster, and useful for code too.

## What this test does not show

- Every number comes from one laptop and a small set of tasks.
  One more or one less solved task can be chance.
- I tested the 4-bit file. The makers also have larger versions and recommend a different one, for NVIDIA cards.
- I ran these tests with Claude Code. It wrote the 16 questions for this test. Many are about AI models, and five are about Ajax itself.
- Claude Code also read the failed answers and the harder passed ones, because the script sometimes judged an answer wrong.
  One of the 96 answers used an earlier chat with the answer of another model. It counts as failed.
- The makers measured Ajax with other tests (GAIA, BrowseComp and WideSearch). I did not repeat them.

## Try it yourself

This is one of the [learnings](../learnings.md) from my tests of local models.
All scripts, answers and results are in [signalpillar/llm-evals](https://github.com/signalpillar/llm-evals).

```sh
git clone https://github.com/signalpillar/llm-evals
cd llm-evals
mise trust && mise install
bb scripts/evals.clj setup ajax
bb scripts/evals.clj test ajax

# In Odysseus. Docker must run.
bb scripts/evals.clj install-odysseus
bb scripts/evals.clj odysseus ajax
```
