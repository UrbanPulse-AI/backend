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

Endpoint contracts (request/response shapes, status codes) will be documented in
[`docs/api-contract.md`](docs/api-contract.md) as each endpoint is built, so the
frontend and backend can move in parallel. Treat that file as the source of truth
for integration.

## Workflow

- Branch per feature; open a PR into `main`.
- CI (`mvn test`) must pass before merge — see `.github/workflows/ci.yml`.
- Keep commits small and focused with clear messages.
- Never commit `.env` or real credentials (see `.gitignore` / `.env.example`).
