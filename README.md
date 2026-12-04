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
   |   Clustering     |   (PostGIS ST_ClusterDBSCAN; Java union-find
   +--------+---------+   fallback on H2 / plain Postgres)              [built]
            |
            v
   +------------------+   complaints, status, SLA deadlines, resolvedAt
   | Postgres/PostGIS |   (plain PostgreSQL features only so far)       [built]
   +------------------+
```

## Tech stack

- Java 17, Spring Boot 3.3 (web, data-jpa, validation, websocket, security, OAuth2 resource server for JWT)
- PostgreSQL 16 + PostGIS 3.4 (docker-compose), Flyway migrations
- Maven, JUnit 5; integration tests on in-memory H2, on real embedded PostgreSQL,
  and on the real PostGIS image via Testcontainers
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

### Demo mode: see it running with no Docker or Postgres

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=demo
```

Then open **http://localhost:8080**. The app starts on an in-memory database
pre-loaded with 15 sample complaints around Patiala (duplicate clusters, overdue
items, resolved on-time and late) and serves a bundled single-page UI: a map of
complaints, a report form with a live category suggestion, an admin list with
status buttons, summary stats, and live updates over WebSocket. Data resets on
every restart.

The bundled UI is a **reference/demo implementation** (plain HTML + JS in
`src/main/resources/static`) so the backend can be shown end to end. It loads
Leaflet, the map tiles, and the STOMP client from public CDNs, so it needs an
internet connection. The team's production frontends are still separate work.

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
  first, optional `page`/`size` pagination), get by id, status updates; input
  validation with per-field errors
- Category classifier: Naive Bayes over the description (English + Hinglish);
  `category` is optional on create and inferred when omitted, rejected with a
  400 if the model isn't confident; `POST /api/classify` previews a suggestion
- Department routing (rule table) and SLA deadline per category
- Enforced status lifecycle (RECEIVED -> ASSIGNED -> IN_PROGRESS -> RESOLVED,
  plus reassign/reopen) with `resolvedAt` tracking, and a `status_history`
  audit trail (`GET /{id}/history`) with a real foreign key to the complaint
- Accountability: `GET /overdue`, `GET /escalated` and `GET /stats`
  (counts, overdue, escalated, SLA compliance rate)
- Duplicate clustering: `GET /clusters`. On PostGIS it runs as
  `ST_ClusterDBSCAN` in the database; on H2 or plain PostgreSQL it falls back
  to haversine + union-find in Java (same results; `urbanpulse.clustering.engine`)
- SLA escalation: a scheduled job escalates open complaints past their deadline
  exactly once, even with several backend instances (each complaint is claimed
  with a conditional UPDATE), pushes an `ESCALATED` event, logs it and, when
  `ESCALATION_WEBHOOK_URL` is set, POSTs it to a webhook (SMS/WhatsApp gateway,
  chat, e-mail relay); `POST /escalate-overdue` runs it on demand
- Guidance: `GET /{id}/guidance` picks the office by the ward that contains the
  complaint (point-in-polygon), then the department office, then a default, and
  fills a ready-made script and checklist
- Public portal API (`/api/public/**`, no login even when login is on): file a
  complaint and get a ticket id like `UP-7K3M9QX2`, track it, add photos (JPEG/PNG/WebP
  checked by content, 5 MB, 5 per complaint), and give feedback once it is resolved;
  plus a department directory (who handles what, the SLA, the escalation path) and a
  map without descriptions or names. Other citizens never see someone's ticket id
- Escalation ladder: department → its Supervisor (SLA missed, or the citizen says
  the "resolved" problem is not solved) → Municipal Commissioner (the Supervisor also
  misses a window, or a second rejection). "Not solved" feedback reopens the
  complaint with a fresh deadline. Officials add resolution photos and see feedback
- Login and roles (CITIZEN, OFFICIAL, AUDITOR): `POST /api/auth/login` issues a
  JWT (HTTP Basic also works). Officials see and act on their own department
  only; complaints record who filed them (never exposed in JSON) and citizens
  list their own with `GET /api/complaints/mine`
- Live WebSocket (STOMP) events on create / status change / escalation, on a
  city-wide topic and a per-department topic; with login on, the CONNECT frame
  needs a token and officials may only subscribe to their own department
- Database schema managed by Flyway migrations (`db/migration`), PostGIS
  enabled automatically when the server has it
- CORS for local frontend dev servers
- Demo mode (`demo` profile): sample data on an in-memory DB plus a bundled
  map/form/admin UI
- Production frontend in [UrbanPulse-AI/web](https://github.com/UrbanPulse-AI/web) (React + TypeScript): a public
  portal (file, ticket tracking, photos, feedback, department directory, map; no login)
  and a separate official portal (login, department-scoped dashboard, escalation queue,
  resolution photos, live updates)
- docker-compose Postgres/PostGIS, GitHub Actions CI, 112 automated tests
  (2 of them need Docker for the real PostGIS image and are skipped without it)

**Known limitations (read before demoing)**
- **Classifier accuracy is unproven.** It scores 36/36 on a small held-out set,
  but both the training data (180 examples) and the held-out set were written
  by hand in one style, so that number is optimistic. Real accuracy needs real
  labelled complaints (see "Improving the classifier" below). It assigns one
  category per report, so complaints that span two issues get one best guess.
- **Login is off by default**, so with default settings anyone can call the
  status-change endpoint. Turn it on (`urbanpulse.security.enabled=true`, real
  users and a `JWT_SECRET`) before exposing the backend. Users come from
  configuration; there is no self-registration or password reset.
- Anyone holding a ticket id can give feedback on it, by design (it is the
  citizen's receipt); the public endpoints have **no rate limiting** or CAPTCHA
  yet, so put them behind one before going live. Photos are kept on the server's
  disk (`UPLOADS_DIR`); a multi-server deployment needs shared/object storage.
- The **ward boundaries and office details are sample data** (four rough zones
  over Patiala). Replace `guidance/guidance-data.json` with real municipal data.
- The bundled demo UI (`/`) does not have a login screen; with the `secure`
  profile use the React frontend.
- The live feed uses Spring's in-memory broker: with several backend instances,
  a client only sees events from the instance it is connected to (escalation
  itself is safe across instances). A shared broker (RabbitMQ/Redis relay) would
  fix that.
- Not built from the original report design: Kafka event streaming, a Redis
  cache for stats, and an LLM baseline to benchmark the classifier.

### Testing against real PostGIS

`PostgisClusteringIntegrationTest` starts the `postgis/postgis:16-3.4` image with
Testcontainers. It runs automatically when Docker is available (GitHub Actions
has it). With Colima instead of Docker Desktop:

```bash
export DOCKER_HOST=unix://$HOME/.colima/default/docker.sock
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
mvn test
```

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
