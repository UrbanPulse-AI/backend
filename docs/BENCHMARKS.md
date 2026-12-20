# Benchmarks

Every number below was measured on the machine described at the end of each
section, with the exact command shown. Nothing is estimated or rounded up. Where
something could not be run, it says **not measured**.

The benchmarks are JUnit classes tagged `benchmark` in
`src/test/java/com/urbanpulse/benchmark`. They never run in `mvn test`; the
`benchmark` Maven profile runs only them and writes its results to
`target/benchmarks/*.md`.

## 1. Category classifier: Naive Bayes, LLM, combined

Command (run on 2026-12-20; these numbers are from the full `mvn -Pbenchmark test` run in section 2):

```bash
mvn -Pbenchmark test -Dtest=ClassifierEvaluationBenchmark
```

Data: `src/test/resources/classifier/heldout-data.txt`, **36 examples, written by
hand by the team in one style and never used for training**. That is a small and
optimistic test set: these results say the code works, not how accurate the
classifier would be on real citizens' complaints.

| Flow | Accuracy | p50 latency | p95 latency | Needed the LLM |
|---|---|---|---|---|
| Naive Bayes only (top guess, confident or not) | 36/36 | 0.003 ms | 0.003 ms | 0 |
| LLM only | not measured | not measured | not measured | |
| Combined (Naive Bayes, then LLM when not confident) | not measured | not measured | not measured | 3/36 |

- Naive Bayes was confident (posterior ≥ 0.5 with at least one known word) on
  33/36 examples, and all 33 were correct. The other 3/36 were not confident:
  in the combined flow those, and only those, would be sent to the LLM.
- Naive Bayes latency: 7,200 timed predictions (each example 200 times) after
  2,000 warm-up predictions, in-process, no HTTP. An earlier run the same day gave
  p95 0.009 ms: at this scale the timer and the JIT move the tail between runs.
- **LLM rows not measured**: no `GEMINI_API_KEY` was available for this run.
  To measure them, run the same command with a key. The class then calls the
  real Gemini API once per example and fills in both rows:

  ```bash
  GEMINI_API_KEY=... mvn -Pbenchmark test -Dtest=ClassifierEvaluationBenchmark
  ```

Live API check (a few real calls, including a prompt-injection attempt):

```bash
GEMINI_API_KEY=... mvn -Pbenchmark test -Dtest=GeminiLiveCheckBenchmark
```

**Not run**: no `GEMINI_API_KEY` was available. Until it is run, the Gemini client
is proven only against the local fake server used by the tests.

Machine: Apple M5 Pro, macOS 26.5.1 (aarch64), 15 CPUs, 24 GB RAM,
OpenJDK 17.0.21.1 (Homebrew), JVM max heap 6144 MB.

## 2. `GET /api/complaints/stats` with and without the cache

Command (run on 2026-12-20; Docker 29.5.2 via Colima for the PostgreSQL and Redis rows):

```bash
DOCKER_HOST=unix://$HOME/.colima/default/docker.sock \
TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock \
mvn -Pbenchmark test
```

Setup: the app on a random port with login off, seeded with **10,000 complaints**
(random category, status, location and SLA deadline, fixed seed 42). Each run makes
50 warm-up requests, then two phases, timed in the client (HTTP round trip and JSON
included):

1. **1 client**: 500 requests one after another.
2. **Load**: 16 concurrent clients, each sending 200 requests back to back
   (3,200 requests), reporting throughput as well.

| Database + cache | Complaints | Phase | p50 | p95 | Throughput |
|---|---|---|---|---|---|
| PostgreSQL 16 (Docker), no cache | 10,000 | 1 client, 500 requests | 76.001 ms | 80.998 ms | |
| PostgreSQL 16 (Docker), no cache | 10,000 | 16 clients x 200 (0 errors) | 252.913 ms | 307.820 ms | 63 req/s |
| PostgreSQL + Redis cache hit (both Docker) | 10,000 | 1 client, 500 requests | 0.532 ms | 0.592 ms | |
| PostgreSQL + Redis cache hit (both Docker) | 10,000 | 16 clients x 200 (0 errors) | 1.240 ms | 1.509 ms | 12650 req/s |
| H2 in memory, no cache | 10,000 | 1 client, 500 requests | 6.924 ms | 7.738 ms | |
| H2 in memory, no cache | 10,000 | 16 clients x 200 (0 errors) | 16.323 ms | 21.827 ms | 956 req/s |
| H2 + Caffeine (in-memory) cache hit | 10,000 | 1 client, 500 requests | 0.544 ms | 0.760 ms | |
| H2 + Caffeine (in-memory) cache hit | 10,000 | 16 clients x 200 (0 errors) | 1.392 ms | 2.057 ms | 9709 req/s |
| H2 + Redis cache hit (Docker) | 10,000 | 1 client, 500 requests | 0.883 ms | 1.355 ms | |
| H2 + Redis cache hit (Docker) | 10,000 | 16 clients x 200 (0 errors) | 1.865 ms | 2.395 ms | 8324 req/s |

What the numbers say, and what they do not:

- **A cache miss is expensive on PostgreSQL** (76 ms with one client) because the
  stats are computed by loading every visible complaint into Java
  (`StatsService.compute`), not with SQL `GROUP BY`. The cache hides that for 30 s
  at a time, but every miss and every first request after a change still pays it.
- The cached runs set the stats TTL to 10 minutes so that they measure cache
  **hits**. With the real 30 s TTL, each visibility scope also pays one miss
  every 30 s, and after every complaint change.
- Everything ran on one laptop: the load generator competed with the app, the
  database and Redis for the same CPUs, and there was no network between them.
  **A real network, other hardware, and loads beyond 16 clients: not measured.**
- Run-to-run variance is real: an earlier run the same day measured H2 without a
  cache at p50 10.958 ms / p95 14.235 ms, Caffeine at 0.988 / 2.167 ms and
  H2 + Redis at 1.114 / 2.287 ms (one client, same setup).

Machine: Apple M5 Pro, macOS 26.5.1 (aarch64), 15 CPUs, 24 GB RAM,
OpenJDK 17.0.21.1 (Homebrew), JVM max heap 6144 MB; Docker 29.5.2 on Colima.
