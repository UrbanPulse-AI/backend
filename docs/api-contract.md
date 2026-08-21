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

## Planned

- `GET /api/complaints/{id}` — single complaint
- `PATCH /api/complaints/{id}/status` — admin status transitions
- Clustering endpoints (duplicate groups by location)
- WebSocket channel for live dashboard updates
