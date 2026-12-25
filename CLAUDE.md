# PayRun

A Spring Boot learning project: a bulk payment engine used to study threads, concurrency and the JVM. All data and payments are fake.

## Read first

- `PAYRUN_PROJECT_BRIEF.md` - scope, architecture, data model, API, labs and build order. Follow it.
- `documentation/c4/` - architecture pictures. Start with `03-components-api.png` and `04-one-payment.png`.
- `documentation/c4/c4/model.json` - the same architecture as text. Quicker to read than the pictures.

## Status

Phase 1 (foundation) is built: both apps, Docker Compose, schema, CSV generator, `sequential` engine, cancel and reconciliation. Run steps are in `README.md` and measured results in `RESULTS.md`. Keep the README progress list and results table up to date.

Left for later on purpose: SSE, `/api/jvm`, Prometheus and Grafana (phase 3), resume after a restart (phase 5, Lab 14).

`03-components-api` and `04-one-payment` need redrawing from `model.json`.

Phase 2 is approved and in four parts: 2a `raw-threads` and Labs 1 to 3, 2b `fixed-pool` and Labs 4 and 7, 2c `completable-future` and Lab 6, 2d `virtual` and Lab 5. Stop after each part.

Now in 2a: the engine is done. Lab 1's broken version is ready and waits for my prediction, then my fixes in `labs/race`. Do not write them for me. Labs 2 and 3 and the JMH module come after that.

Update this section after each phase.

## How to work with me

- I know Spring Boot well. Explain concurrency and JVM decisions, not basic Spring.
- Build one phase at a time, then stop and wait for me.
- Before each lab, ask me to predict the result. Give a hint and let me try before showing the fix.
- Never invent benchmark numbers. Run the code and record real results in `RESULTS.md`.
- In writing, use hyphens, never em dashes.

## Rules that must not break

1. Save every CSV row as `PENDING` before processing starts.
2. Never hold a database transaction open during a provider call.
3. A provider timeout means `UNKNOWN`, not `FAILED`. Retry only with the same idempotency key.
4. Money is `BigDecimal` in Java and `NUMERIC` in PostgreSQL. Never `double`.
5. All engines share the same feeder, checks, ledger and provider client. Only the threading differs.
6. Broken lab code stays in the `labs` package behind the `labs` profile. Labs may break these rules on purpose; the main code may not.
7. Name every thread pool and shut down every executor.
8. Test concurrency with latches or barriers, not `Thread.sleep`.

## Keeping the docs true

If the architecture changes, update `model.json` and the brief, and tell me the diagrams need redrawing. Do not edit the pictures by hand.
