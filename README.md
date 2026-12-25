# PayRun

A bulk payment engine for learning threads, concurrency and the JVM. It pays 10,000 people from one CSV file through a slow provider, first one at a time and then with different threading models.

The rules are the ones a real system would need: never spend the same money twice, never pay the same person twice, and always prove that the money adds up.

**All data and payments are fake.** There is no real provider and no real money.

## Results so far

The same 10,000 payments, with a provider that takes 200 ms per call:

| Engine | Workers | Time | Reconciled |
|---|---|---|---|
| `sequential` | 1 | 35 min 56.7 s | Yes |
| `raw-threads` | 50 | 44.9 s | Yes |

One run each on a laptop. See [RESULTS.md](RESULTS.md) for the machine, the settings and a breakdown.

## Run it

You need Docker, and Java 25 for the file generator and the tests.

```bash
java tools/GeneratePayments.java 10000      # writes data/payments-10000.csv
docker compose up --build -d

curl -F file=@data/payments-10000.csv 'localhost:8080/api/batches?engine=raw-threads'
```

The upload returns a batch id. Use it to follow the batch:

```bash
curl localhost:8080/api/batches/1                   # status and counts
curl localhost:8080/api/batches/1/reconciliation    # does the money add up?
curl localhost:8081/stats                           # what the provider really paid
curl -X POST localhost:8080/api/batches/1/cancel    # stop after the payments in flight
```

The API uses port 8080, the mock provider 8081 and PostgreSQL 5433.

- **Faster provider:** `PROVIDER_LATENCY=5ms docker compose up -d`. `compose.yaml` lists the other settings.
- **Tests:** `./mvnw verify`. They start their own PostgreSQL in Docker.
- **Stop:** `docker compose down`. Add `-v` to delete the database too.

Do not restart the provider during a batch. It keeps past payments in memory, so it would forget which ones it has already paid.

## How it works

<img src="documentation/c4/02-containers.png" alt="Container diagram: the PayRun API reserves money in PostgreSQL and sends each payment to the mock provider" width="420">

The demo page in the diagram is planned but not built yet.

1. Every CSV row is saved as `PENDING` before any processing starts.
2. One feeder thread reads payments from the database into a bounded queue.
3. The chosen engine decides which threads take payments from that queue.
4. Each payment goes through the same steps: check, reserve the money, call the provider, settle.

Only step 3 differs between engines, so comparing them is fair.

Three decisions protect the money:

- **No database transaction stays open during a provider call.** Each step is a short transaction of its own.
- **A timeout means `UNKNOWN`, not `FAILED`.** The provider may have paid. The payment is retried with the same idempotency key, and its money stays reserved until there is a clear answer.
- **The balance check and the deduction are one SQL statement**, so two workers cannot spend the same money.

## The labs

Each lab breaks something on purpose: predict, run the broken version, study the evidence, fix it and prove the fix with a test. Labs exist only under the `labs` profile:

```bash
SPRING_PROFILES_ACTIVE=labs docker compose up -d
curl -X POST localhost:8080/api/labs/race/broken
```

## Progress

- [x] **Phase 1, foundation:** both apps, schema, `sequential` engine, reconciliation
- [ ] **Phase 2, threading:** `raw-threads` and Labs 1 and 2 are done. Next are Labs 3 to 7, `fixed-pool`, `completable-future` and `virtual`
- [ ] **Phase 3, observability:** metrics, Grafana, JFR
- [ ] **Phase 4, JVM:** Labs 8 to 12
- [ ] **Phase 5, resilience:** Labs 13 and 14, including resuming a batch after a crash
- [ ] **Phase 6, demo page**

## Find your way around

| Path | Contents |
|---|---|
| `payrun-api/` | The payment engine |
| `mock-provider/` | A fake mobile money API that is slow, limited and sometimes fails |
| `tools/` | The CSV generator and the benchmark script |
| `documentation/c4/` | Architecture diagrams |
| [`PAYRUN_PROJECT_BRIEF.md`](PAYRUN_PROJECT_BRIEF.md) | Full scope, data model, API and all 14 labs |

Built with Java 25, Spring Boot 4, PostgreSQL, Flyway, Testcontainers and Docker Compose.
