# API Contract

Source of truth for frontend/backend integration. Updated as endpoints are built.

Base URL (local): `http://localhost:8080`

---

## POST /api/complaints

Create a complaint. Server sets `id`, `status`, `department`, and `createdAt`.

**Request body**

```json
{
  "description": "Large pothole near market crossing",
  "category": "POTHOLE",
  "latitude": 30.354,
  "longitude": 76.366
}
```

`category` is one of: `POTHOLE`, `GARBAGE`, `WATER_LEAKAGE`, `STREETLIGHT`,
`DRAINAGE`, `ILLEGAL_CONSTRUCTION`.

**Response — 201 Created**

```json
{
  "id": 1,
  "description": "Large pothole near market crossing",
  "category": "POTHOLE",
  "status": "RECEIVED",
  "latitude": 30.354,
  "longitude": 76.366,
  "department": "Public Works Department",
  "createdAt": "2026-08-21T06:40:00Z",
  "slaDeadline": null
}
```

---

## GET /api/complaints

List all complaints.

**Response — 200 OK**: JSON array of complaint objects (same shape as above).

---

## GET /api/complaints/{id}

Fetch a single complaint.

**Response — 200 OK**: complaint object (same shape as POST response).

**Response — 404 Not Found**

```json
{
  "status": 404,
  "error": "Not Found",
  "message": "No complaint found with id 999",
  "timestamp": "2026-08-21T06:40:00Z"
}
```

---

## PATCH /api/complaints/{id}/status

Admin status transition. No transition graph is enforced yet (any status can
follow any status) — that validation is planned once the admin UI needs it.

**Request body**

```json
{ "status": "ASSIGNED" }
```

`status` is one of: `RECEIVED`, `ASSIGNED`, `IN_PROGRESS`, `RESOLVED`.

**Response — 200 OK**: updated complaint object.
**Response — 404 Not Found**: same shape as GET /{id}'s 404.
**Response — 400 Bad Request**: `status` missing.

---

## Planned

- Clustering endpoints (duplicate groups by location)
- WebSocket channel for live dashboard updates
