# Contributing

UrbanPulse AI is a 4-person semester project. Backend/ML is owned in this repo;
the other three roles work against the API contract as endpoints are built.

## Roles

| Owner        | Area                        | Responsibilities                                                                 |
|--------------|-----------------------------|----------------------------------------------------------------------------------|
| Teammate 1   | **Map dashboard**           | Frontend map view of complaints and clusters; consumes GET endpoints / WebSocket |
| Teammate 2   | **Complaint form + admin UI** | Citizen submission form and admin screens (status updates, assignment)         |
| Teammate 3   | **Dataset + docs**          | Sample/seed complaint data, category taxonomy, and project documentation         |
| Backend/ML   | **API, classifier, DB**     | This repo — REST API, routing classifier, clustering, PostGIS schema             |

## API contract

Request/response shapes, status codes, and the WebSocket protocol for every
endpoint that exists are in [`docs/api-contract.md`](docs/api-contract.md). Treat
it as the source of truth for integration; if the backend changes, that file
changes in the same commit. Browser calls from `localhost:5173` and
`localhost:3000` already work (CORS); tell the backend owner if you use another origin.

## Where each role starts

Run `mvn spring-boot:run -Dspring-boot.run.profiles=demo` and open
http://localhost:8080 to see a working reference UI on sample data (no Docker
needed). Its code is in `src/main/resources/static/app.js` and shows exactly how
each endpoint and the WebSocket are called.

- **Map dashboard:** `GET /api/complaints` for current state, then subscribe to
  `/topic/complaints` over WebSocket for live updates; `GET /api/complaints/clusters`
  for duplicate groups and `GET /api/complaints/stats` for headline numbers.
- **Complaint form + admin UI:** `POST /api/classify` as the user types to suggest
  a category, `POST /api/complaints` to submit (category optional; handle the 400
  that asks the citizen to pick one), `PATCH /api/complaints/{id}/status` for the
  admin flow (handle the 409 for illegal moves), `GET /api/complaints/overdue`.
- **Dataset + docs:** the highest-value task is real labelled complaints for the
  classifier. Add lines in the form `CATEGORY|complaint text` (English or Hinglish)
  to `src/main/resources/classifier/training-data.txt`, and keep a *separate*
  evaluation set that is never trained on. Aim for several hundred real examples.

## Workflow

- Branch per feature; open a PR into `main`.
- CI (`mvn test`) must pass before merge — see `.github/workflows/ci.yml`.
- Keep commits small and focused with clear messages.
- Never commit `.env` or real credentials (see `.gitignore` / `.env.example`).
