# Benchmarks

Every number below was measured on the machine described at the end of each
section, with the exact command shown. Nothing is estimated or rounded up. Where
something could not be run, it says **not measured**.

The benchmarks are JUnit classes tagged `benchmark` in
`src/test/java/com/urbanpulse/benchmark`. They never run in `mvn test`; the
`benchmark` Maven profile runs only them and writes its results to
`target/benchmarks/*.md`.

## 1. Category classifier: Naive Bayes, LLM, combined

Command (run on 2026-12-20):

```bash
mvn -Pbenchmark test -Dtest=ClassifierEvaluationBenchmark
```

Data: `src/test/resources/classifier/heldout-data.txt`, **36 examples, written by
hand by the team in one style and never used for training**. That is a small and
optimistic test set: these results say the code works, not how accurate the
classifier would be on real citizens' complaints.

| Flow | Accuracy | p50 latency | p95 latency | Needed the LLM |
|---|---|---|---|---|
| Naive Bayes only (top guess, confident or not) | 36/36 | 0.003 ms | 0.009 ms | 0 |
| LLM only | not measured | not measured | not measured | |
| Combined (Naive Bayes, then LLM when not confident) | not measured | not measured | not measured | 3/36 |

- Naive Bayes was confident (posterior ≥ 0.5 with at least one known word) on
  33/36 examples, and all 33 were correct. The other 3/36 were not confident:
  in the combined flow those, and only those, would be sent to the LLM.
- Naive Bayes latency: 7,200 timed predictions (each example 200 times) after
  2,000 warm-up predictions, in-process, no HTTP.
- **LLM rows not measured**: no `GEMINI_API_KEY` was available for this run.
  To measure them, run the same command with a key. The class then calls the
  real Gemini API once per example and fills in both rows:

  ```bash
  GEMINI_API_KEY=... mvn -Pbenchmark test -Dtest=ClassifierEvaluationBenchmark
  ```

Machine: Apple M5 Pro, macOS 26.5.1 (aarch64), 15 CPUs, 24 GB RAM,
OpenJDK 17.0.21.1 (Homebrew), JVM max heap 6144 MB.

## 2. `GET /api/complaints/stats` with and without the cache

Command (run on 2026-12-20; Docker via Colima for the Redis row):

```bash
DOCKER_HOST=unix://$HOME/.colima/default/docker.sock \
TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock \
mvn -Pbenchmark test -Dtest='Stats*Benchmark'
```

Setup: the app on a random port with login off and an in-memory H2 database,
seeded with **10,000 complaints** (random category, status, location and SLA
deadline, fixed seed 42). Each run makes 50 warm-up requests, then times 500
sequential `GET /api/complaints/stats` requests over HTTP on localhost, measured
in the test client (so the time includes the HTTP round trip and JSON).

| Cache | Complaints | Requests timed | p50 | p95 |
|---|---|---|---|---|
| No cache (stats TTL 0s) | 10,000 | 500 | 10.958 ms | 14.235 ms |
| Caffeine (in-memory) cache hit | 10,000 | 500 | 0.988 ms | 2.167 ms |
| Redis cache hit (Redis 7 in Docker, same machine) | 10,000 | 500 | 1.114 ms | 2.287 ms |

Notes, so these are not over-read:

- The cached runs set the stats TTL to 10 minutes so that they measure cache
  **hits**. With the real 30 s TTL, each visibility scope also pays one miss
  (about the no-cache time) every 30 s, and after every complaint change.
- H2 in memory, not PostgreSQL: the no-cache time would be different against
  PostgreSQL over a network. **PostgreSQL: not measured.**
- Redis ran in Docker on the same laptop, so there is almost no network latency.
  **Redis on another host: not measured.**
- One client, sequential requests. **Concurrent load: not measured.**

Machine: Apple M5 Pro, macOS 26.5.1 (aarch64), 15 CPUs, 24 GB RAM,
OpenJDK 17.0.21.1 (Homebrew), JVM max heap 6144 MB; Docker 29.5.2 on Colima.
