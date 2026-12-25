# PayRun results

Measured numbers only. Predictions are labelled as predictions.

To run it yourself, see [README.md](README.md).

## Machine

| | |
|---|---|
| CPU | Intel Core Ultra 7 155U, 14 logical CPUs |
| Memory | 15 GiB |
| OS | Linux 7.0.0-44-generic |
| Java | OpenJDK 25.0.5.1+2-LTS (Temurin image, in Docker) |
| JVM flags | None set. The JVM chose G1 and a maximum heap of 3,872 MiB |
| Container limits | None |
| Database | PostgreSQL 18.7 in Docker, default settings |

API, provider and database all share this machine, and it was in normal use during the runs.

## Baseline: `sequential`, 25 December 2026

One run each, not an average. Provider settings: 2% declined, 0.5% of first calls time out.

| Payments | Provider latency | Time | Payments per second | Succeeded | Failed | Reconciled |
|---|---|---|---|---|---|---|
| 10,000 | 200 ms | 35 min 56.7 s | 4.6 | 9,668 | 332 | Yes |
| 1,000 | 5 ms | 20.0 s | 49.9 | 964 | 36 | Yes |

In both runs the provider's paid count and paid total matched ours exactly. For the 10,000 run that was 9,668 payments and 2,396,974.76.

The 332 failures were 182 declined by the provider and 50 each for a bad recipient, an amount over the limit and a duplicate row. 44 payments timed out on the first call. All 44 succeeded on a retry with the same key, and the provider paid each one once.

### Why not 33 min 20 s?

The brief predicts 2,000 s. The run took 2,156.7 s. The first three rows are calculated from the call counts and settings; the last row is what remains.

| Part | Seconds |
|---|---|
| 9,850 normal provider calls x 200 ms (150 payments failed a check and were never sent) | 1,970.0 |
| 44 timeouts x 2 s | 88.0 |
| 44 waits before a retry x 200 ms | 8.8 |
| Everything else: checks, commits, HTTP and timer overhead | 89.9 |

"Everything else" is about 9 ms per payment. It has not been broken down further.

## `raw-threads`, 25 December 2026

One run, same file and machine as the baseline, 200 ms latency. The provider limit was 250, and the client had 200 permits, more than the 50 workers could use. The database pool had its default 10 connections.

| Engine | Workers | Time | Payments per second | Succeeded | Failed | 429s | Reconciled |
|---|---|---|---|---|---|---|---|
| `sequential` | 1 | 2,156.7 s | 4.6 | 9,668 | 332 | not checked | Yes |
| `raw-threads` | 50 | 44.9 s | 222.6 | 9,668 | 332 | 0 | Yes |

That is 48.0 times faster with 50 times the workers. Both engines gave the same counts for every status and failure reason, and the provider's paid total was again 2,396,974.76.

## Lab 1: vanishing money, 25 December 2026

100 threads each deduct $1 from an in-memory $100,000, 1,000 times, with no locking. The balance should end at 0.00. Ten runs in a row, in the order they ran:

| Run | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9 | 10 |
|---|---|---|---|---|---|---|---|---|---|---|
| Balance left | 56,829 | 35,464 | **0** | 54,046 | 62,690 | 61,048 | 57,728 | 57,373 | 53,883 | 59,836 |

`balance = balance.subtract(amount)` is a read, a calculation and a write. Two threads can read the same balance, and then the second write erases the first. Run 3 was correct by luck, so one passing run proves nothing.

### The fixes

`synchronized`, `ReentrantLock` and `AtomicLong` each ended at exactly 0.00 in 20 out of 20 runs (`RaceLabTest`).

### Speed

Millions of deductions per second on one shared float, higher is better. JMH 1.37, 2 forks, 3 measured iterations of 1 s each, on the host with OpenJDK 25.0.5.1 and no JVM flags. The error is JMH's 99.9% interval.

| Version | 1 thread | 100 threads |
|---|---|---|
| broken | 100.9 ± 5.8 | 16.6 ± 2.9 |
| `synchronized` | 50.2 ± 2.1 | 5.5 ± 1.3 |
| `ReentrantLock` | 46.0 ± 16.7 | 19.9 ± 2.0 |
| `AtomicLong` | 170.2 ± 8.0 | 24.9 ± 14.6 |

- Every version is slower in total with 100 threads than with 1. Threads sharing one value do not add speed.
- With 100 threads, `ReentrantLock` beat `synchronized` clearly. `AtomicLong` and `ReentrantLock` are too close to rank, because the error ranges overlap.
- These are short runs on a laptop that does nothing but deduct. One real payment waits about 200 ms for the provider, so none of these differences would show in a batch.

Repeat with `tools/benchmark.sh FloatBenchmark -t 100`.

## Lab 2: the worker that never stops, 25 December 2026

A worker loops on a plain `boolean running`. Another thread sets it to false, then waits up to 3 s. OpenJDK 25.0.5.1, two runs of each row, both the same.

| JVM mode | Asked to stop at once | Asked after 1 s |
|---|---|---|
| Interpreter only (`-Xint`) | Stopped | Stopped |
| C1 compiler only (`-XX:TieredStopAtLevel=1`) | Stopped | Stopped |
| Default, with the C2 compiler | Stopped | **Still running after 3 s** |

In the app, the stuck thread was `RUNNABLE` with 7.51 s of CPU time after 7.52 s of life, and the container used 100.7% CPU. Only a restart cleared it.

Both fixes, `volatile` and interruption, stopped the worker after the same 1 s warm-up.

## Lab 3: frozen transfers, 25 December 2026

One thread moves $1 from A to B 100,000 times while another moves $1 from B to A. The broken version locks the source account first, so the two threads take the locks in opposite order.

| Version | Runs | Finished | Time per run |
|---|---|---|---|
| Source account first (broken) | 10 | 0, deadlocked every time | Gave up after 5 s |
| Lowest id first | 5 | 5 | 16 to 43 ms |
| `tryLock` for 1 ms, then retry | 5 | 5, with 8 to 56 retries | 16 to 66 ms |

The balances were exact after every fixed run. The fixed runs shared one JVM and include its warm-up, so these times do not rank the two fixes.

In the app, both stuck threads were `BLOCKED` with less than 1 ms of CPU time after 5.29 s. The container used 0.16% CPU and its health check still said `UP`. `jcmd 1 Thread.print` named both threads and ended with "Found 1 deadlock."
