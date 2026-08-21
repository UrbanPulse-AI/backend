# UrbanPulse AI

Municipal grievance routing, geo-clustering, and accountability platform.

## Problem

Citizens report municipal grievances (potholes, garbage, water leakage, faulty
streetlights, drainage, illegal construction), but complaints get misrouted, the
same issue is filed dozens of times, and nobody is held to a resolution deadline.
UrbanPulse AI addresses three things at once: **routing intelligence** (a
classifier sends each complaint to the correct department), **duplicate
clustering** (geo-clustering with PostGIS collapses many reports of the same
issue into one accountable item), and **SLA accountability** (every complaint
carries a resolution deadline and a status trail so delays are visible).

## Architecture

```
                +------------------+
   Citizen ---> |   REST API       |   POST /api/complaints
                | (Spring Boot)    |   GET  /api/complaints
                +--------+---------+
                         |
                         v
                +------------------+      routes complaint -> department
                |   Classifier     |      (stub now; ML/NLP intent model later)
                +--------+---------+
                         |
                         v
                +------------------+      collapses duplicate reports by
                |   Clustering     |      location (PostGIS, planned)
                +--------+---------+
                         |
                         v
                +------------------+      complaints, status, SLA deadlines
                | Postgres/PostGIS |
                +--------+---------+
                         |
                         v
                +------------------+      live updates (planned)
                |   WebSocket      |
                +--------+---------+
                         |
                         v
                +------------------+
                |  Map Dashboard   |
                +------------------+
```

## Tech stack

- Java 17, Spring Boot 3.3 (web + data-jpa)
- PostgreSQL 16 + PostGIS 3.4
- Maven, JUnit 5 (integration tests on in-memory H2)
- GitHub Actions CI (`mvn test` on every push)

## Run locally

Prerequisites: JDK 17, Maven, Docker (for the database).

```bash
# 1. Start Postgres + PostGIS
cp .env.example .env
docker-compose up -d

# 2. Run the app
mvn spring-boot:run
```

The API comes up on `http://localhost:8080`.

```bash
# Create a complaint
curl -X POST http://localhost:8080/api/complaints \
  -H "Content-Type: application/json" \
  -d '{"description":"Large pothole near market","category":"POTHOLE","latitude":30.354,"longitude":76.366}'

# List complaints
curl http://localhost:8080/api/complaints
```

## Test

```bash
mvn test
```

Tests use an in-memory H2 database (test profile), so **Postgres does not need
to be running** to test.

## Status

Honest snapshot of where the skeleton is.

**Built and working**
- Spring Boot project (Maven, Java 17), layered packages (api / model /
  repository / service / classifier)
- `Complaint` entity + `Category` / `Status` enums
- `POST /api/complaints` and `GET /api/complaints`, persisted via JPA
- Category → department routing (stub classifier)
- docker-compose Postgres/PostGIS + `.env.example`
- Integration tests (H2) and GitHub Actions CI

**Planned**
- ML/NLP intent classifier over free-text descriptions (replacing the stub)
- Geo-clustering of duplicate reports with PostGIS
- SLA deadline assignment and breach tracking
- WebSocket live updates to the map dashboard
- Complaint form + admin UI, and the map dashboard frontend
- API contract docs in `docs/api-contract.md`

## Team

Solo backend/ML (this repo) + 3 teammates on frontend/data — see
[CONTRIBUTING.md](CONTRIBUTING.md).
