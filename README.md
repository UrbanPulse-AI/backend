# UrbanPulse AI

Municipal grievance routing, geo-clustering, and accountability platform.

## Problem

Citizens report municipal grievances (potholes, garbage, water leakage, faulty
streetlights, drainage, illegal construction), but complaints get misrouted, the
same issue is filed dozens of times, and nobody is held to a resolution deadline.
UrbanPulse AI addresses three things at once: **routing intelligence** (a text
classifier infers the issue type from the citizen's description and sends it to
the correct department), **duplicate clustering** (geo-clustering collapses many
reports of the same issue into one accountable item), and **SLA accountability**
(every complaint carries a resolution deadline and an enforced status trail, with
overdue and compliance metrics so delays are visible).

## Architecture

```
  Complaint form / Admin UI                       Map dashboard
            |                                          ^
            v                                          | live events
   +------------------+                       +------------------+
   |    REST API      |---------------------->|    WebSocket     |  [built]
   |  (Spring Boot)   |   create / status     |  /ws -> /topic/  |
   +--------+---------+   change events       |   complaints     |
            |                                 +------------------+
            v
   +------------------+   description -> category (Naive Bayes), category ->
   |   Classifier     |   department (rules), category -> SLA deadline  [built]
   +--------+---------+
            |
            v
   +------------------+   groups same-category reports within a radius
   |   Clustering     |   (haversine + union-find in app code; PostGIS
   +--------+---------+   ST_ClusterDBSCAN planned)                     [built, interim]
            |
            v
   +------------------+   complaints, status, SLA deadlines, resolvedAt
   | Postgres/PostGIS |   (plain PostgreSQL features only so far)       [built]
   +------------------+
```

## Tech stack

- Java 17, Spring Boot 3.3 (web, data-jpa, validation, websocket)
- PostgreSQL 16 + PostGIS 3.4 (docker-compose)
- Maven, JUnit 5; integration tests on in-memory H2 plus one on real embedded PostgreSQL
- GitHub Actions CI (`mvn test` on every push)

## Run locally

Prerequisites: JDK 17, Maven, and Docker Desktop (only for the database).

```bash
# 1. Start Postgres + PostGIS
cp .env.example .env
docker-compose up -d

# 2. Run the app
mvn spring-boot:run
```

The API comes up on `http://localhost:8080`. Try it:

```bash
# Create a complaint; omit "category" and the server infers it from the text
curl -X POST http://localhost:8080/api/complaints \
  -H "Content-Type: application/json" \
  -d '{"description":"Large pothole near market, road is damaged","latitude":30.354,"longitude":76.366}'

# List complaints (filters: status, category, department)
curl "http://localhost:8080/api/complaints?status=RECEIVED"

# Dashboard metrics and overdue complaints
curl http://localhost:8080/api/complaints/stats
curl http://localhost:8080/api/complaints/overdue
```

Full request/response shapes, error codes, and the WebSocket protocol are in
[docs/api-contract.md](docs/api-contract.md).

## Test

```bash
mvn test
```

Most tests use an in-memory H2 database, so **Postgres does not need to be
running**. One test (`PostgresCompatibilityIntegrationTest`) starts a real
embedded PostgreSQL on first run, which downloads binaries and adds ~30-60s.

## Status

Honest snapshot of where the backend is.

**Built and tested**
- Complaint API: create, list (filter by status/category/department, newest
  first), get by id, status updates; input validation with per-field errors
- Category classifier: Naive Bayes over the description (English + Hinglish);
  `category` is optional on create and inferred when omitted, rejected with a
  400 if the model isn't confident; `POST /api/classify` previews a suggestion
- Department routing (rule table) and SLA deadline per category
- Enforced status lifecycle (RECEIVED -> ASSIGNED -> IN_PROGRESS -> RESOLVED,
  plus reassign/reopen) with `resolvedAt` tracking
- Accountability: `GET /overdue` (open complaints past SLA) and `GET /stats`
  (counts, overdue, SLA compliance rate)
- Duplicate clustering: `GET /clusters` (haversine + union-find in app code)
- Live WebSocket (STOMP) events on create / status change
- CORS for local frontend dev servers
- docker-compose Postgres/PostGIS, GitHub Actions CI, 39 automated tests

**Known limitations (read before demoing)**
- **Classifier accuracy is unproven.** It scores 36/36 on a small held-out set,
  but both the training data (180 examples) and the held-out set were written
  by hand in one style, so that number is optimistic. Real accuracy needs real
  labelled complaints (see "Improving the classifier" below). It assigns one
  category per report, so complaints that span two issues get one best guess.
- **No PostGIS usage yet.** The database image includes PostGIS, but clustering
  runs in application code (O(n^2) per category, fine for a pilot).
- **No authentication.** Anyone can call the status-change endpoint.
- Tested against PostgreSQL 14 (embedded), not the PostGIS 16 image in
  docker-compose. Schema is auto-created by Hibernate (`ddl-auto=update`);
  production would need Flyway/Liquibase migrations.
- No pagination on the list endpoint; WebSocket uses an in-memory broker, so it
  assumes a single backend instance.

**Planned**
- Move clustering to PostGIS `ST_ClusterDBSCAN` and verify on the real image
- Auth/roles (citizen vs admin), pagination, DB migrations
- SLA-breach alerting (overdue is queryable today; nothing notifies yet)
- Frontends: complaint form + admin UI, map dashboard (teammates)
- Real labelled dataset to measure and improve the classifier (teammate)

## Improving the classifier

The model trains at startup from
[`src/main/resources/classifier/training-data.txt`](src/main/resources/classifier/training-data.txt),
one `CATEGORY|complaint text` per line. To improve it, append real labelled
complaints there and restart; no code changes needed. Keep a separate evaluation
set (like `src/test/resources/classifier/heldout-data.txt`) that is never added
to training, and report accuracy on that.

## Team

Backend/ML (this repo) + 3 teammates on frontend and data. See
[CONTRIBUTING.md](CONTRIBUTING.md).
