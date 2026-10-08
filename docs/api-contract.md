# API Contract

Source of truth for frontend/backend integration. Everything below is
implemented and covered by tests. Example values are illustrative.

- Base URL (local): `http://localhost:8080`
- All bodies are JSON (`Content-Type: application/json`). Timestamps are ISO-8601 UTC strings.
- CORS: browser calls to `/api/**` are allowed from `http://localhost:5173` and
  `http://localhost:3000` by default. For another origin, set the
  `CORS_ALLOWED_ORIGINS` env var (comma-separated) before starting the backend.
- Login and roles exist but are **off by default** (work in progress). With the default
  settings every endpoint is open, **including PATCH status**; do not expose the backend
  publicly like that. See "Login and roles" below.

## Endpoint summary

| Method | Path                              | Purpose                                         |
|--------|-----------------------------------|-------------------------------------------------|
| POST   | `/api/complaints`                 | Create a complaint (category optional)          |
| GET    | `/api/complaints`                 | List complaints, newest first, optional filters |
| GET    | `/api/complaints/{id}`            | One complaint                                   |
| PATCH  | `/api/complaints/{id}/status`     | Move a complaint through its lifecycle          |
| GET    | `/api/complaints/{id}/history`    | Status trail of one complaint                   |
| GET    | `/api/complaints/{id}/guidance`   | Office, script and checklist for the citizen    |
| GET    | `/api/complaints/overdue`         | Open complaints past their SLA deadline         |
| GET    | `/api/complaints/escalated`       | Complaints the SLA job has escalated            |
| POST   | `/api/complaints/escalate-overdue`| Run the SLA escalation check now                |
| GET    | `/api/complaints/stats`           | Dashboard metrics                               |
| GET    | `/api/complaints/clusters`        | Likely-duplicate groups (for the map)           |
| POST   | `/api/classify`                   | Preview the category/department for a text      |
| WS     | `/ws` → `/topic/complaints`       | Live create/status-change events                |

## The Complaint object

```json
{
  "id": 1,
  "description": "Large pothole near market crossing",
  "category": "POTHOLE",
  "status": "RECEIVED",
  "latitude": 30.354,
  "longitude": 76.366,
  "department": "Public Works Department",
  "createdAt": "2026-10-08T11:20:00Z",
  "slaDeadline": "2026-10-11T11:20:00Z",
  "resolvedAt": null,
  "categoryConfidence": null,
  "escalatedAt": null,
  "escalatedTo": null
}
```

- `escalatedAt` / `escalatedTo`: set once by the SLA escalation job when an open complaint
  passes its deadline, e.g. `"Supervisor, Public Works Department"`; null otherwise. They
  stay set after the complaint is resolved (it records that it was escalated).
- `category`: `POTHOLE` | `GARBAGE` | `WATER_LEAKAGE` | `STREETLIGHT` | `DRAINAGE` | `ILLEGAL_CONSTRUCTION`
- `status`: `RECEIVED` | `ASSIGNED` | `IN_PROGRESS` | `RESOLVED`
- `department`, `slaDeadline`, `createdAt`, `status` are set by the server.
- `slaDeadline` = `createdAt` + turnaround by category: water leakage 1 day, garbage 2,
  pothole 3, drainage 3, streetlight 5, illegal construction 7.
- `resolvedAt` is null until the complaint reaches `RESOLVED` (and cleared again on reopen).
- `categoryConfidence` is a number in [0,1] when the server **inferred** the category, and
  `null` when the citizen chose it.
- Department routing: POTHOLE/DRAINAGE → Public Works Department; GARBAGE → Sanitation
  Department; WATER_LEAKAGE → Water Supply Board; STREETLIGHT → Electrical / Street
  Lighting; ILLEGAL_CONSTRUCTION → Town Planning & Enforcement.

## Errors

Errors raised by the API share one shape:

```json
{
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "fieldErrors": { "latitude": "latitude must be between -90 and 90" },
  "timestamp": "2026-10-08T11:20:00Z"
}
```

`fieldErrors` is present only for validation failures. Codes used: `400` invalid
input, `401` not logged in and `403` not allowed (both only when login is enabled),
`404` unknown complaint id, `409` illegal status change.

Caveat: a bad *query-string or path value* (e.g. `?status=NOPE`, `/api/complaints/abc`)
returns `400` in Spring Boot's default error format rather than the shape above —
treat any `400` as "bad request" and don't rely on `message` there.

---

## POST /api/complaints

Create a complaint. `category` is **optional**: if omitted, the server infers it from
`description`; if it can't do so confidently the request fails with `400` so the form can
ask the citizen to pick one.

**Request**

```json
{
  "description": "Water pipeline burst on the main road",
  "category": "WATER_LEAKAGE",
  "latitude": 30.354,
  "longitude": 76.366
}
```

| Field         | Required | Rules                                           |
|---------------|----------|-------------------------------------------------|
| `description` | yes      | non-blank, max 2000 chars                       |
| `category`    | no       | one of the category values; inferred if omitted |
| `latitude`    | yes      | number in [-90, 90]                             |
| `longitude`   | yes      | number in [-180, 180]                           |

**201 Created** — the Complaint object.

**400** — validation failure (with `fieldErrors`), malformed JSON, unknown `category`
value, or category not inferable:

```json
{
  "status": 400,
  "error": "Bad Request",
  "message": "category is required: it could not be inferred confidently from the description (best guess GARBAGE at 18% confidence). Please choose a category.",
  "timestamp": "2026-10-08T11:20:00Z"
}
```

## GET /api/complaints

List complaints, **newest first**. All filters optional and combinable.

| Query param  | Example                          |
|--------------|----------------------------------|
| `status`     | `?status=RECEIVED`               |
| `category`   | `?category=POTHOLE`              |
| `department` | `?department=Sanitation Department` (exact match) |

**200 OK** — array of Complaint objects. **400** for an unknown `status`/`category` value.

## GET /api/complaints/{id}

**200 OK** — the Complaint. **404** if no such id.

## PATCH /api/complaints/{id}/status

```json
{ "status": "ASSIGNED" }
```

Allowed moves (steps can't be skipped, so every complaint has a full trail):

```
RECEIVED ──> ASSIGNED ──> IN_PROGRESS ──> RESOLVED
                 ^             |              |
                 └─ reassign ──┘              └─ reopen ──> IN_PROGRESS
```

**200 OK** — updated Complaint (`resolvedAt` set when moving to `RESOLVED`, cleared on reopen).
**404** unknown id. **400** `status` missing or not a valid value.
**409 Conflict** — move not allowed (including setting the current status again):

```json
{
  "status": 409,
  "error": "Conflict",
  "message": "Cannot move a complaint from RECEIVED to RESOLVED; allowed next status: [ASSIGNED]",
  "timestamp": "2026-10-08T11:20:00Z"
}
```

## GET /api/complaints/{id}/history

*Work in progress.* Every status change of one complaint, oldest first. The first entry is
the filing itself (`fromStatus` is null). Written together with the change, so it never
disagrees with the complaint's current status.

**200 OK**

```json
[
  { "id": 1, "complaintId": 7, "fromStatus": null,       "toStatus": "RECEIVED",    "changedAt": "2026-10-08T11:20:00Z", "changedBy": null },
  { "id": 2, "complaintId": 7, "fromStatus": "RECEIVED", "toStatus": "ASSIGNED",    "changedAt": "2026-10-08T14:02:10Z", "changedBy": "pwd.official" }
]
```

`changedBy` is the logged-in username, or null when login is off. **404** for an unknown id.

## GET /api/complaints/{id}/guidance

*Work in progress.* What the citizen should do next: which office to visit, what to say,
and what to bring. Content comes from `guidance/guidance-data.json`.

**200 OK**

```json
{
  "trackingId": 7,
  "department": "Public Works Department",
  "office": {
    "name": "Public Works Department, Zonal Office (sample)",
    "address": "Sample address, Patiala, Punjab",
    "latitude": 30.3398,
    "longitude": 76.3869,
    "hours": "Mon-Fri, 10:00-17:00 (sample)"
  },
  "script": "Hello, I filed a complaint on 8 Oct 2026 about pothole near 30.35400, 76.36600. My tracking id is 7. ...",
  "checklist": ["A printout or screenshot of your tracking id (7)", "A photo ID (...)", "..."],
  "sampleData": true,
  "note": "SAMPLE DATA: these office details are placeholders for the demo, not real contact information."
}
```

The tracking id is the complaint id. While `sampleData` is true the office details are
placeholders: show the `note` to the user. One office per department for now; choosing the
office by the citizen's ward is not built. **404** for an unknown id.

## POST /api/complaints/escalate-overdue

*Work in progress.* Runs the SLA escalation check immediately. The same check runs
automatically on a timer (every 60 s by default). Every open complaint past its deadline
that has not been escalated yet is escalated once (`escalatedAt` and `escalatedTo` are
set and an `ESCALATED` event is published); calling it again returns 0.

**200 OK**: `{ "escalated": 2, "complaintIds": [4, 9] }`

Escalation currently means recording who the complaint goes to; nobody is notified yet.

## GET /api/complaints/escalated

Complaints that have been escalated (open or resolved), most recently escalated first.
**200 OK**: array of Complaint objects.

## GET /api/complaints/overdue

Complaints that are **not** `RESOLVED` and whose `slaDeadline` has passed, most overdue
first. **200 OK** — array of Complaint objects (possibly empty).

## GET /api/complaints/stats

Aggregate numbers for the dashboard. **200 OK**

```json
{
  "total": 4,
  "byStatus":     { "RECEIVED": 1, "ASSIGNED": 0, "IN_PROGRESS": 1, "RESOLVED": 2 },
  "byCategory":   { "POTHOLE": 2, "GARBAGE": 1, "WATER_LEAKAGE": 1, "STREETLIGHT": 0, "DRAINAGE": 0, "ILLEGAL_CONSTRUCTION": 0 },
  "byDepartment": { "Public Works Department": 2, "Sanitation Department": 1, "Water Supply Board": 1 },
  "overdue": 1,
  "escalated": 1,
  "resolved": 2,
  "resolvedWithinSla": 1,
  "slaComplianceRate": 0.5
}
```

`escalated` counts open complaints the SLA job has escalated. Every status and category key
is always present (zero if none); `byDepartment` only lists departments that have complaints. `slaComplianceRate` = `resolvedWithinSla / resolved`,
and is `null` until at least one complaint is resolved.

## GET /api/complaints/clusters

Groups of likely-duplicate complaints: same category, linked within `radiusMeters`
of each other (single-linkage, so A–B–C form one group if B bridges them). Only groups
of 2 or more are returned.

| Query param    | Default | Notes                          |
|----------------|---------|--------------------------------|
| `radiusMeters` | `150`   | Distance threshold for linking |

**200 OK**

```json
[
  {
    "category": "POTHOLE",
    "centerLatitude": 30.35015,
    "centerLongitude": 76.36007,
    "complaintIds": [1, 2, 3],
    "count": 3
  }
]
```

Implementation note: grouping runs in application code (haversine distance +
union-find), O(n²) per category — fine for a pilot's volume. It is **not** a PostGIS
query yet; the response shape won't change if it moves to `ST_ClusterDBSCAN`.

## POST /api/classify

Preview what the server would infer from a description, without creating anything —
for showing a live "Looks like: Garbage → Sanitation Department" hint in the form.

**Request**: `{ "description": "Kachra utha nahi raha hai kai din se" }` (non-blank, max 2000 chars)

**200 OK**

```json
{
  "category": "GARBAGE",
  "confidence": 0.97,
  "confident": true,
  "department": "Sanitation Department",
  "scores": { "POTHOLE": 0.001, "GARBAGE": 0.97, "WATER_LEAKAGE": 0.004, "STREETLIGHT": 0.002, "DRAINAGE": 0.02, "ILLEGAL_CONSTRUCTION": 0.003 }
}
```

`confident` is `true` when `confidence >= 0.5` and at least one word was recognised;
only then will `POST /api/complaints` accept the complaint without a `category`.
If `confident` is `false`, show the citizen a category picker (you can pre-select
`category` as a suggestion). The classifier understands English and common
Hinglish, and picks a single best category even for reports that mix issues.

## WebSocket — live updates

STOMP over WebSocket. Connect to `ws://localhost:8080/ws` (plain WebSocket, no
SockJS) and subscribe to `/topic/complaints`. Every successful create or status
change publishes:

```json
{
  "type": "CREATED",
  "complaint": { "id": 7, "status": "RECEIVED", "...": "full Complaint object" }
}
```

`type` is `CREATED`, `STATUS_CHANGED` or `ESCALATED`; `complaint` is the object as it is after
the change.
Rejected requests publish nothing. Example with `@stomp/stompjs`:

```js
import { Client } from '@stomp/stompjs';

const client = new Client({ brokerURL: 'ws://localhost:8080/ws' });
client.onConnect = () => {
  client.subscribe('/topic/complaints', (msg) => {
    const { type, complaint } = JSON.parse(msg.body);
    // update the map marker / list for complaint.id
  });
};
client.activate();
```

Messages are not replayed: a client that connects late (or reconnects) should call
`GET /api/complaints` first to load current state, then apply live events on top.

---

## Login and roles

*Work in progress, off by default.* Set `urbanpulse.security.enabled=true` to turn it on;
the `secure` profile does that and adds throwaway **demo accounts** (see
`application-secure.properties`; never use those passwords on a reachable server).
Login is HTTP Basic (`Authorization: Basic ...`); there is no login page or token yet.

| Role | May do |
| --- | --- |
| `CITIZEN` | File complaints, preview classification, read a complaint, its history and guidance |
| `OFFICIAL` | Everything a citizen can, plus change status, run the escalation check and read stats, overdue, escalated and clusters; **only for their own department** |
| `AUDITOR` | Read everything across all departments, including stats; cannot change anything |

An official's list, get-by-id, history, guidance, stats, overdue, escalated and clusters cover
only their own department; asking for another department's complaint returns `403`, and
`?department=` cannot widen the view. Anonymous callers get `401` except for the bundled UI page.
Status changes and filings record the username in the history (`changedBy`).

Known gaps: users are defined in configuration and held in memory; citizens can read any
complaint by id because complaints do not record an owner yet; the WebSocket feed requires
login but is not department-scoped, and browsers cannot send Basic credentials on a WebSocket,
so the live map needs a token-based login to work with this switched on.

## Not built yet

- Token-based login, citizen-owned complaints, and a department-scoped live feed
- Pagination on `GET /api/complaints`
- Moving duplicate clustering into PostGIS
- Choosing the guidance office by the citizen's ward
- Event streaming (Kafka) and a Redis cache
