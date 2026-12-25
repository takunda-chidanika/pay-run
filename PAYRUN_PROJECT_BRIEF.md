# PayRun - Bulk Payment Engine

A Spring Boot project for learning threads, concurrency and the JVM by building one realistic system, breaking it on purpose, measuring it, and fixing it.

## 1. The real-world problem

An organisation uploads a CSV of 10,000 payments (salaries, supplier payments, aid disbursements). Each payment must be validated, checked, deducted from the organisation's float, sent to a slow mobile money provider, and recorded.

- The provider takes about 200 ms per call. One at a time, 10,000 payments take **about 33 minutes**.
- Two threads must never spend the same money.
- A retry must never pay the same person twice.
- The provider accepts only a limited number of calls at once.
- A large file must not crash the server.

Every threading and JVM topic below exists because this problem needs it.

**The demo in one line:** the same payment file goes from about 33 minutes to seconds, and not a cent goes missing.

## 2. Scope

**In:** CSV upload, payment processing, mock provider, live progress, reconciliation, metrics, break-it labs.

**Out:** real payment providers, real money, user accounts, microservices, Kafka, Kubernetes. All data is generated and fake.

## 3. Stack

- Java 25 (LTS). Also install Java 21 for one comparison in Lab 5
- Current stable Spring Boot 4.x, Maven, Spring Web MVC (not WebFlux, because we want to see threads)
- PostgreSQL, Flyway, Spring JDBC
- Actuator, Micrometer, Prometheus, Grafana
- JUnit, Testcontainers, k6 for load, JMH for microbenchmarks
- JDK tools: `jcmd`, JDK Flight Recorder (JFR), JDK Mission Control (JMC), VisualVM, Eclipse MAT
- Docker Compose

## 4. Architecture

Two Spring Boot apps in one Maven repo:

1. **payrun-api** - the engine
2. **mock-provider** - a fake mobile money API with configurable latency, failure rate, timeouts and concurrency limit. It returns HTTP 429 when overloaded and logs each idempotency key it receives

```
CSV upload -> CSV Intake -> save every row as PENDING -> return 202
                                      |
              Batch Feeder reads unfinished payments from PostgreSQL
                                      |
                               bounded queue
                                      |
                       Payment Engine (chosen threading model)
                                      |
      checks -> reserve float (commit) -> wait for a provider permit
              -> mark SENT (commit) -> provider call -> settle (commit)
                                      |
                        live progress (SSE) + metrics
```

Three rules the diagrams depend on:

1. Rows are saved before any processing, so a crash never loses a payment. The same feeder handles a normal start and a restart.
2. No database transaction stays open during the provider call.
3. All engines share the same feeder, checks, ledger and provider client. Only the threading changes, so comparisons are fair.

The C4 diagrams are in `documentation/c4/`, and their source files are in `documentation/c4/c4/`.

### Switchable engines

All engines implement one interface, so they can be compared fairly:

```java
public interface PaymentEngine {
    String name();
    BatchResult process(PaymentBatch batch);
}
```

| Engine | Teaches |
|---|---|
| `sequential` | The baseline |
| `raw-threads` | `Thread`, `start`, `join`, and why nobody does this in production |
| `fixed-pool` | `ThreadPoolExecutor`, queues, rejection policies |
| `completable-future` | Combining async steps |
| `virtual` | Virtual threads with a `Semaphore` limit |

### Data model

- `account` (id, name, balance, version)
- `batch` (id, account_id, engine, status, total, succeeded, failed, created_at, started_at, finished_at)
- `payment` (id, batch_id, recipient, amount, status, idempotency_key UNIQUE, attempts, last_error)
- `ledger_entry` (id, account_id, payment_id, type, amount, created_at)

Payment states: `PENDING -> RESERVED -> SENT -> SUCCEEDED | FAILED | UNKNOWN`

Two more moves: `PENDING -> FAILED` when a check fails or the float is too low, and `UNKNOWN -> SENT` on a retry.

`RESERVED` means the provider was never called. `SENT` is saved before the call, so after a crash it means the provider may have paid.

Ledger types: `OPENING`, `RESERVE`, `SETTLE`, `RELEASE`. The `OPENING` entry holds the opening balance that reconciliation needs.

A duplicate is the same recipient and amount as an earlier row in the same batch. The same file may be uploaded again as a new batch, so engines can be compared on it.

A timeout means `UNKNOWN`, not `FAILED`. The provider may have paid. Resolve it by checking status or retrying with the same idempotency key.

Money is `BigDecimal` in Java and `NUMERIC` in PostgreSQL. Never `double`.

### API

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/batches?engine=virtual` | Upload a CSV, return 202 and a batch id |
| GET | `/api/batches/{id}` | Status and totals |
| POST | `/api/batches/{id}/cancel` | Stop a batch after the payment in flight |
| GET | `/api/batches/{id}/events` | Live progress (SSE) |
| GET | `/api/batches/{id}/reconciliation` | Prove the money adds up |
| GET | `/api/jvm` | Threads, heap, GC, active collector |
| POST | `/api/labs/{name}/{broken or fixed}` | Run a lab (`labs` profile only) |

## 5. The labs

Every lab follows the same loop: **predict -> run the broken version -> capture evidence -> explain -> fix -> prove it with a test.**

Broken code lives in a `labs` package behind a Spring profile, so it can never run by default.

### Part A - Threading

**Lab 1: Vanishing money (race condition)**
100 threads each deduct $1 from an in-memory float of $100,000, 1,000 times. The balance should reach zero, but it does not.
Fix it with `synchronized`, `ReentrantLock` and atomics (store cents in an `AtomicLong`), then compare speed. Finally, fix the real version in SQL: `UPDATE ... SET balance = balance - ? WHERE id = ? AND balance >= ?`
*Lesson: read-modify-write is not atomic, and a Java lock does not protect you across two servers.*

**Lab 2: The worker that never stops (visibility)**
A worker loops on a plain `boolean running`. Another thread sets it to false, but the worker may never see it.
Fix it with `volatile`, then with interruption.
*Lesson: the Java Memory Model and happens-before. This bug depends on JIT compilation, so it may not appear on every run.*

**Lab 3: Frozen transfers (deadlock)**
Transfer A to B and B to A at the same time, each locking its source account first.
Find the deadlock with `jcmd <pid> Thread.print`. Fix it with consistent lock ordering, then try `tryLock` with a timeout.
*Lesson: read a thread dump with confidence.*

**Lab 4: Sizing the pool**
Run 10,000 payments with pools of 1, 10, 50 and 200. Try an unbounded queue, a bounded queue, and each rejection policy.
*Lesson: queues hide overload, bounded queues create back-pressure, and pool size depends on waiting versus computing.*

**Lab 5: Virtual threads**
Start one virtual thread per payment and limit provider calls with a `Semaphore`. Then remove the limit and watch the 429 responses.
Next, block inside `synchronized` on Java 21 and again on Java 25. Compare `jdk.VirtualThreadPinned` events in JFR.
*Lesson: virtual threads make waiting cheap. They do not make CPUs, databases or providers faster. JDK 24 removed most `synchronized` pinning.*

**Lab 6: Parallel checks**
Each payment needs a recipient check, a limit check and a duplicate check. Run them together with `CompletableFuture`, adding timeouts and error handling. The lab uses simulated slow checks. The main path runs its checks one after another, because two of the three are tiny in-memory comparisons.
*Lesson: always pass your own executor. Do not block the common pool.*

**Lab 7: CPU-bound work**
Compute a risk score that burns CPU. Compare 1 thread, one thread per core, 200 threads, and virtual threads.
*Lesson: beyond the core count, more threads add little or make things slower.*

### Part B - JVM

**Lab 8: Heap blowout**
With `-Xmx256m`, load a very large CSV into a `List`, then stream it instead.
Capture the crash with `-XX:+HeapDumpOnOutOfMemoryError` and open it in Eclipse MAT.
*Lesson: heap, stack and metaspace, and what an object really costs.*

**Lab 9: The slow leak**
Cache every processed payment in a static map that never evicts. Watch old-generation memory climb after each GC, take a heap dump, and follow the path to the GC root. Repeat with a `ThreadLocal` that is never removed in a pooled thread.
*Lesson: a leak in Java means objects you still reference but no longer need.*

**Lab 10: Choosing a garbage collector**
Run the same load with Serial, Parallel, G1 and ZGC. Record throughput, p99 latency, maximum pause and memory use from `-Xlog:gc*`.
*Lesson: there is no best collector, only trade-offs.*

**Lab 11: JIT warm-up**
Time the risk score on the first call and after many calls. Watch with `-XX:+PrintCompilation`, then measure properly with JMH.
*Lesson: why naive Java benchmarks lie.*

**Lab 12: The JVM in a container**
Run with 512 MB and 1 CPU, then 2 GB and 2 CPUs. Check `/api/jvm` for the heap size and collector the JVM selected.
*Lesson: the JVM picks defaults from the resources it sees. Set `-XX:MaxRAMPercentage` and the collector on purpose.*

### Part C - Production behaviour

**Lab 13: The hidden bottleneck**
Use virtual threads with the default database connection pool. Hold a transaction open during the provider call and watch connections run out. Then move the call outside the transaction.
*Lesson: speeding up one stage only moves the queue.*

**Lab 14: Kill it halfway**
Force-kill the app in the middle of a batch and restart it. It must resume without paying anyone twice. Then add graceful shutdown.
*Lesson: threads die, so state must live in the database.*

## 6. Expected results

Best-case arithmetic for 10,000 payments at 200 ms each, ignoring all other work:

| Setup | Calls in flight | Best possible time |
|---|---|---|
| Sequential | 1 | 2,000 s (about 33 min) |
| Fixed pool | 50 | 40 s |
| Virtual threads + semaphore | 200 | 10 s |

Formula: `time = payments x latency / calls in flight`

These are predictions, not results. Record your real numbers in `RESULTS.md` and explain every gap. A fixed pool of 200 should come close to virtual threads here. The difference shows in memory use and at much higher concurrency.

## 7. Build order

1. **Foundation** - both apps, Docker Compose, schema, CSV generator, sequential engine, reconciliation
2. **Threading** - the other engines, Labs 1 to 7
3. **Observability** - metrics, Grafana dashboard, JFR recording script
4. **JVM** - Labs 8 to 12
5. **Resilience** - Labs 13 and 14
6. **Demo page** - one simple page with an engine picker, live progress, thread count and heap chart

If time is short, build phase 1 plus Labs 1, 3, 4, 5 and 9. That is already a strong demo.

## 8. Definition of done

- [ ] `docker compose up` starts everything
- [ ] Every engine processes the same 10,000 payments and reconciles exactly
- [ ] Opening balance = closing balance + successful payments + amounts still reserved
- [ ] The provider never pays one idempotency key twice, even after a crash
- [ ] Each lab has a broken version, a fixed version, a test for the fix, and a short note
- [ ] `RESULTS.md` holds measured numbers with machine specs, Java version and JVM flags

## 9. Five-minute demo

1. Start a batch on `sequential`. Show the estimated 33 minutes, then cancel it.
2. Run the same file on `virtual`. It finishes in seconds.
3. Run the race condition lab. Money disappears. Run the fix. It balances.
4. Trigger the deadlock and find it live in a thread dump.
5. Kill the app mid-batch, restart it, and show that reconciliation still passes.

## 10. Instructions for Claude Code

- I am an experienced Spring Boot developer. This is a **learning project**, so explain concurrency and JVM decisions, not basic Spring.
- Build one phase at a time. Stop after each phase and wait for me.
- Before each lab, ask me to predict the result. Do not reveal the answer first.
- For each fix, give me a hint and let me try before you write the solution.
- Never invent benchmark numbers. Run the code and record what happened.
- Test concurrency with latches or barriers, not `Thread.sleep`.
- Keep broken code inside the `labs` package and profile.
- Name every thread pool, and shut down every executor.
- Check that JVM flags work on the installed Java version before using them.
- Prefer simple, readable code over extra abstraction.

**First prompt to use:**

> Read PAYRUN_PROJECT_BRIEF.md. Plan phase 1 only: list the modules, files and database schema, and any decisions you need from me. Do not write code until I approve the plan.
