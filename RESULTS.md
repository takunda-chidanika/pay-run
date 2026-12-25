# PayRun results

Measured numbers only. Predictions are labelled as predictions.

## How to run

```
java tools/GeneratePayments.java 10000          # writes data/payments-10000.csv
docker compose up --build -d                    # API on 8080, provider on 8081, PostgreSQL on 5433
curl -F file=@data/payments-10000.csv 'localhost:8080/api/batches?engine=sequential'
curl localhost:8080/api/batches/1
curl localhost:8080/api/batches/1/reconciliation
curl localhost:8081/stats                       # what the provider really paid
curl -X POST localhost:8080/api/batches/1/cancel
```

- Tests: `./mvnw verify` (needs Docker).
- Change the provider for one run: `PROVIDER_LATENCY=5ms docker compose up -d`. See `compose.yaml` for the other settings.
- Restarting the provider clears its memory of past keys and its stats. Do not restart it during a batch.
- `docker compose down -v` deletes the database and starts again.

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
