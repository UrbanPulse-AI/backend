# API Contract

Source of truth for frontend/backend integration. Everything below is
implemented and covered by tests. Example values are illustrative.

- Base URL (local): `http://localhost:8080`
- All bodies are JSON (`Content-Type: application/json`). Timestamps are ISO-8601 UTC strings.
- CORS: browser calls to `/api/**` are allowed from `http://localhost:5173` and
  `http://localhost:3000` by default. For another origin, set the
  `CORS_ALLOWED_ORIGINS` env var (comma-separated) before starting the backend.
- Every response carries an `X-Correlation-ID` header. Send your own (letters, digits
  and `-`, at most 64 characters) to follow a request through the server logs;
  otherwise, or if it is invalid, the server generates one. It is exposed to browsers
  through CORS and repeated as `correlationId` in error bodies.
- Login and roles are **off by default**. With the default settings every endpoint is
  open, **including PATCH status**; do not expose the backend publicly like that. See
  "Login and roles" below.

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
| GET    | `/api/complaints/mine`            | Complaints the logged-in user filed             |
| GET    | `/api/complaints/{id}/images`     | Photos of a complaint (citizen + department)    |
| POST   | `/api/complaints/{id}/images`     | Official adds a resolution photo (multipart)    |
| GET    | `/api/complaints/{id}/feedback`   | Citizen feedback on each resolution             |
| POST   | `/api/classify`                   | Preview the category/department for a text (public) |
| GET    | `/api/public/departments`         | Directory: who handles what, SLA, escalation path (public) |
| POST   | `/api/public/complaints`          | File without login; returns the ticket (public) |
| GET    | `/api/public/complaints`          | Public map markers, no text or names (public)   |
| GET    | `/api/public/tickets/{ticketId}`  | Track a complaint by ticket id (public)         |
| GET    | `/api/public/tickets/{ticketId}/guidance` | Next steps; the script quotes the ticket id (public) |
| POST   | `/api/public/tickets/{ticketId}/feedback` | Rate the fix; "not solved" reopens + escalates (public) |
| POST   | `/api/public/tickets/{ticketId}/images`   | Add a photo of the problem (public, multipart) |
| GET    | `/api/public/images/{name}`       | A photo (public; the name is a random UUID)     |
| GET    | `/api/auth/config`                | Is login switched on? (public)                  |
| POST   | `/api/auth/login`                 | Username + password → JWT bearer token          |
| GET    | `/api/auth/me`                    | Who the current token belongs to                |
| WS     | `/ws` → `/topic/complaints`, `/topic/departments/{slug}` | Live create/status/escalation events |

## The Complaint object

```json
{
  "id": 1,
  "ticketId": "UP-7K3M9QX2",
  "escalationLevel": 0,
  "reopenCount": 0,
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

- `ticketId`: the citizen's public tracking id, `UP-` + 8 random characters without
  look-alikes (no 0/O, 1/I/L, U). Holding it lets anyone track the complaint, add photos
  and give feedback, so it is only included for the citizen who filed it, officials,
  auditors, and everyone when login is off; other citizens and the city-wide live topic
  never get it. Complaints that existed before V4 got `UP-` + their zero-padded id.
- `escalationLevel`: 0 = with the department, 1 = the department's Supervisor,
  2 = Municipal Commissioner (see "Escalation ladder" below). `reopenCount`: how many times
  the citizen said a resolved complaint was not solved.
- `escalatedAt` / `escalatedTo`: when and to whom it was last escalated, e.g.
  `"Supervisor, Public Works Department"`; null if never. They stay set after the
  complaint is resolved (it records that it was escalated).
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
  "timestamp": "2026-10-08T11:20:00Z",
  "correlationId": "3f1c2a9e-7b4d-4e0a-9c55-1d2e3f4a5b6c"
}
```

`fieldErrors` is present only for validation failures. Codes used: `400` invalid
input, `401` not logged in and `403` not allowed (both only when login is enabled),
`404` unknown complaint id, `409` illegal status change, `429` too many requests.

### 429 Too Many Requests

Write endpoints are limited per client: the logged-in user, or the IP address when
anonymous. One limit holds across all backend instances (kept in Redis).

| Group    | Endpoints (all `POST`)                                                   | Default per minute | Setting |
|----------|---------------------------------------------------------------------------|--------------------|---------|
| classify | `/api/classify`                                                           | 60 | `RATE_LIMIT_CLASSIFY_PER_MINUTE` |
| file     | `/api/complaints`, `/api/public/complaints` (shared)                      | 10 | `RATE_LIMIT_COMPLAINTS_PER_MINUTE` |
| write    | `/api/public/tickets/{id}/feedback`, `/api/public/tickets/{id}/images`, `/api/complaints/{id}/images` (shared) | 20 | `RATE_LIMIT_WRITES_PER_MINUTE` |
| login    | `/api/auth/login`, always per IP address                                  | 10 | `RATE_LIMIT_LOGIN_PER_MINUTE` |

Short bursts up to the limit are allowed. Requests that fail (a 404 for an unknown
ticket, a 401 for a wrong password) still count. Over the limit, the response has a
`Retry-After` header (seconds) and the usual error body with `"status": 429`.

Caveat: a bad *query-string or path value* (e.g. `?status=NOPE`, `/api/complaints/abc`)
returns `400` in Spring Boot's default error format rather than the shape above —
treat any `400` as "bad request" and don't rely on `message` there.

---

## POST /api/complaints

Create a complaint. `category` is **optional**: if omitted, the server infers it from
`description` with Naive Bayes, then, only if that is not confident and the LLM fallback
is configured, with the LLM; if neither can, the request fails with `400` so the form can
ask the citizen to pick one. When the LLM chose the category, `categoryConfidence` is
`null` (there is no probability for it).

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

### Pagination

Add `page` (0-based) and optionally `size` (default 20, max 100) to get one page
instead of the whole array; filters still apply:

```json
{ "content": [ { "...": "Complaint" } ], "page": 0, "size": 20, "totalElements": 57, "totalPages": 3 }
```

**400** for `page < 0` or `size` outside 1..100. Without `page` the response is the
plain array, as before.

## GET /api/complaints/mine

The complaints the logged-in user filed, newest first (an empty array when login is
off). Who filed a complaint is never part of the Complaint JSON, so the public map
does not reveal reporters.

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

Every status change of one complaint, oldest first. The first entry is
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

What the citizen should do next: which office to visit, what to say, and what to
bring. Content comes from `guidance/guidance-data.json`.

**200 OK**

```json
{
  "trackingId": 7,
  "department": "Public Works Department",
  "ward": "Patiala Zone A (north-west, sample)",
  "office": {
    "name": "Public Works Department, Zone A Office (sample)",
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
placeholders: show the `note` to the user. The office is the one for the complaint's
department in the ward whose boundary contains the complaint; outside every known ward it
is the department's city-wide office (and `ward` is null). **404** for an unknown id.

## Escalation ladder

| Level | Who answers for it | How it gets there |
| --- | --- | --- |
| 0 | The routed department | Complaint filed; SLA by category |
| 1 | Supervisor, *department* | SLA deadline missed (SLA job), or the citizen says the "resolved" problem is not solved |
| 2 | Municipal Commissioner | Still open one more full SLA window after reaching the Supervisor, or the citizen rejects a resolution a second time |

When the citizen says "not solved", the complaint goes back to `IN_PROGRESS`, gets a fresh
SLA deadline (`now` + the category's window), `reopenCount` goes up, and the history row's
`changedBy` is `citizen-feedback`. `GET /api/public/departments` publishes this ladder per
department, built from the same rules the backend enforces.

## POST /api/complaints/escalate-overdue

Runs the SLA escalation check immediately. The same check runs
automatically on a timer (every 60 s by default). Every open complaint past its deadline
that has not been escalated yet goes to level 1, and every level-1 complaint still open one
SLA window after that goes to level 2 (`escalatedAt`, `escalatedTo` and `escalationLevel` are
set and an `ESCALATED` event is published); each step happens once, so calling it again
returns 0.

**200 OK**: `{ "escalated": 2, "complaintIds": [4, 9] }`

Each complaint is claimed with a conditional database update, so it is escalated (and
notified) exactly once even when several backend instances run the job. Every escalation is
logged and, when `ESCALATION_WEBHOOK_URL` is set, POSTed there as JSON
(`{event, complaintId, category, department, escalatedTo, escalationLevel, reopenCount, reason, slaDeadline, escalatedAt, text}`)
for an SMS/WhatsApp gateway, chat webhook or e-mail relay.

## GET /api/complaints/escalated

Complaints that have been escalated (open or resolved), most recently escalated first.
**200 OK**: array of Complaint objects.

## GET /api/complaints/overdue

Complaints that are **not** `RESOLVED` and whose `slaDeadline` has passed, most overdue
first. **200 OK** — array of Complaint objects (possibly empty).

## GET /api/complaints/stats

Aggregate numbers for the dashboard, scoped like the list (an official sees their own
department). Cached for up to 30 s per scope; any complaint change makes it stale as
soon as the change commits.
**200 OK**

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
| `radiusMeters` | `150`   | Distance threshold for linking, greater than 0 and at most 10000 (else 400) |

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

Implementation note: on PostGIS this is `ST_ClusterDBSCAN(eps, minpoints := 2)`
partitioned by category, run in the database. On H2 or PostgreSQL without PostGIS the
same grouping runs in Java (haversine + union-find). Both give the same groups.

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
  "scores": { "POTHOLE": 0.001, "GARBAGE": 0.97, "WATER_LEAKAGE": 0.004, "STREETLIGHT": 0.002, "DRAINAGE": 0.02, "ILLEGAL_CONSTRUCTION": 0.003 },
  "decidedBy": "NAIVE_BAYES"
}
```

`decidedBy` says which step picked `category`:

| `decidedBy`   | Meaning                                                                 | `confident` |
|---------------|-------------------------------------------------------------------------|-------------|
| `NAIVE_BAYES` | Naive Bayes was confident (`confidence >= 0.5`, at least one known word) | `true`      |
| `LLM`         | Naive Bayes was not, and the LLM fallback answered                      | `true`      |
| `NONE`        | Neither: `category` is only Naive Bayes's best guess                     | `false`     |

`confidence` and `scores` are always the Naive Bayes numbers. The LLM is asked only when a
`GEMINI_API_KEY` is configured; without one, `decidedBy` is never `LLM`. Only when
`confident` is `true` will `POST /api/complaints` accept the complaint without a `category`
(the same text gives the same decision).
If `confident` is `false`, show the citizen a category picker (you can pre-select
`category` as a suggestion). The classifier understands English and common
Hinglish, and picks a single best category even for reports that mix issues.

## WebSocket — live updates

STOMP over WebSocket. Connect to `ws://localhost:8080/ws` (plain WebSocket, no
SockJS) and subscribe to `/topic/complaints` (every department) or
`/topic/departments/{slug}` (one department; the slug is the department name in
lower case with runs of other characters turned into `-`, e.g.
`public-works-department`, `electrical-street-lighting`). Every successful create,
status change or escalation publishes to both:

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

With login on, send the token in the CONNECT frame:
`new Client({ brokerURL, connectHeaders: { Authorization: 'Bearer ' + token } })`.
A CONNECT without a valid token is refused, and an `OFFICIAL` may only subscribe to
their own department's topic (any other SUBSCRIBE closes the session).

---

## Public portal API (no login)

These work for anyone, logged in or not, even with login on. The ticket id is the
citizen's proof of filing, like a courier receipt.

### POST /api/public/complaints

Same body and rules as `POST /api/complaints` (category optional). If a valid token is
sent, the complaint is also recorded as that user's (`/mine`). **201** with a ticket view:

```json
{
  "ticketId": "UP-7K3M9QX2",
  "category": "POTHOLE",
  "description": "Huge pothole on the main road",
  "department": "Public Works Department",
  "status": "RECEIVED",
  "latitude": 30.35, "longitude": 76.36,
  "createdAt": "...", "slaDeadline": "...", "resolvedAt": null,
  "overdue": false,
  "escalationLevel": 0,
  "responsible": "Public Works Department",
  "escalatedAt": null,
  "reopenCount": 0,
  "feedbackOpen": false,
  "timeline": [{ "fromStatus": null, "toStatus": "RECEIVED", "at": "...", "by": "Citizen" }],
  "images": [],
  "feedback": [],
  "ladder": [
    { "level": 0, "holder": "Public Works Department", "trigger": "Complaint filed; must be resolved within 3 days" },
    { "level": 1, "holder": "Supervisor, Public Works Department", "trigger": "..." },
    { "level": 2, "holder": "Municipal Commissioner", "trigger": "..." }
  ]
}
```

`responsible` is who answers for the complaint right now. Timeline `by` is `Citizen`,
`Department` or `Citizen feedback`; official usernames are never shown.

### GET /api/public/tickets/{ticketId}

The same view. Case, spaces and the `UP-` prefix are forgiven (`7k3m9qx2` works).
Unknown or malformed → **404**.

### GET /api/public/tickets/{ticketId}/guidance

Same shape as `GET /api/complaints/{id}/guidance`, but the script and checklist quote the
ticket id instead of the internal complaint id.

### POST /api/public/tickets/{ticketId}/feedback

`{ "rating": 1-5, "resolved": true|false, "comment": "optional, max 1000" }` → **200** with
the updated ticket view. Only while the complaint is `RESOLVED` and once per resolution
(`feedbackOpen` says whether it is accepted now); otherwise **409**. `resolved: false`
reopens and escalates it (see "Escalation ladder").

### POST /api/public/tickets/{ticketId}/images and POST /api/complaints/{id}/images

`multipart/form-data` with the photo in a field named `file`. JPEG, PNG or WebP, checked
from the file's bytes (a renamed script is rejected with **400**); at most 5 MB (**413**)
and 5 photos per complaint (**409**). The public one adds a `REPORT` photo; the
`/api/complaints/{id}/images` one is for officials of the owning department and adds a
`RESOLUTION` photo by default (`?kind=REPORT` to override). **201**:

```json
{ "id": 3, "kind": "RESOLUTION", "contentType": "image/png", "sizeBytes": 48211,
  "uploadedAt": "...", "url": "/api/public/images/5f0c...e2.png" }
```

Photos are stored on disk under `urbanpulse.uploads.dir` (`UPLOADS_DIR`, default
`./uploads`) with a random name; `url` serves them without login.

### GET /api/public/departments

```json
[{
  "name": "Public Works Department",
  "handles": [
    { "category": "POTHOLE", "slaHours": 72, "sla": "3 days" },
    { "category": "DRAINAGE", "slaHours": 72, "sla": "3 days" }
  ],
  "escalation": [ { "level": 0, "holder": "...", "trigger": "..." }, "..." ]
}]
```

### GET /api/public/complaints

The newest 500 complaints as map markers:
`{id, category, status, department, latitude, longitude, createdAt, overdue}`; no description,
filer or ticket id.

## Login and roles

Off by default. Set `urbanpulse.security.enabled=true` to turn it on; the `secure`
profile does that and adds throwaway **demo accounts** (see
`application-secure.properties`; never use those passwords on a reachable server).
For real use, also set a `JWT_SECRET` of at least 32 bytes.

### Getting a token

`GET /api/auth/config` (public) → `{ "securityEnabled": true }`

`POST /api/auth/login` with `{ "username": "pwd.official", "password": "..." }` →

```json
{
  "token": "eyJhbGciOiJIUzI1NiJ9...",
  "tokenType": "Bearer",
  "expiresAt": "2026-12-03T17:30:00Z",
  "username": "pwd.official",
  "role": "OFFICIAL",
  "department": "Public Works Department"
}
```

Send it as `Authorization: Bearer <token>` on every request. Tokens last
`urbanpulse.security.jwt.ttl-minutes` (60 by default). Wrong credentials → **401**;
login switched off → **404**. `GET /api/auth/me` returns `{username, role, department}`.
HTTP Basic (`Authorization: Basic ...`) is still accepted for scripts and tests.

| Role | May do |
| --- | --- |
| `CITIZEN` | File complaints, preview classification, read complaints, their history and guidance, list their own (`/mine`) |
| `OFFICIAL` | Everything a citizen can, plus change status, add resolution photos, run the escalation check and read stats, overdue, escalated and clusters; **only for their own department** |
| `AUDITOR` | Read everything across all departments, including stats; cannot change anything |

An official's list, get-by-id, history, guidance, stats, overdue, escalated and clusters cover
only their own department; asking for another department's complaint returns `403`, and
`?department=` cannot widen the view. Anonymous callers get `401` except for the bundled UI
page, `/api/auth/config`, `/api/auth/login`, `/api/public/**`, `POST /api/classify` and the
WebSocket handshake (the STOMP CONNECT is
checked instead). Filings and status changes record the username in the history (`changedBy`).

Known limits: users are defined in configuration (no self-registration or password reset);
citizens can read every complaint, by design, because the city map is public (but not other
people's ticket ids). Writes are rate limited per client (see "429 Too Many Requests"); reads are not.

Demo accounts in the `secure` profile: `citizen`, one official per department
(`pwd.official`, `sanitation.official`, `water.official`, `electrical.official`,
`planning.official`), `auditor`, and `commissioner` (read-only across all departments).

## Kafka events (optional)

With `KAFKA_ENABLED=true`, every complaint change is also published to the Kafka topic
`urbanpulse.complaint-events` (`KAFKA_TOPIC`). Key: the complaint id. Headers: `eventId`,
`eventType`, `X-Correlation-ID`. Value:

```json
{
  "eventId": "6f0c0d8e-2a1b-4f7e-9a51-3c2d1e0f9b87",
  "type": "ESCALATED",
  "occurredAt": "2026-12-20T13:40:00Z",
  "complaintId": 42,
  "category": "POTHOLE",
  "department": "Public Works Department",
  "status": "ASSIGNED",
  "escalationLevel": 1,
  "slaDeadline": "2026-12-20T12:40:00Z"
}
```

`type` is `CREATED`, `STATUS_CHANGED` or `ESCALATED` (a "not solved" reopen sends
`STATUS_CHANGED` then `ESCALATED`). Delivery is at-least-once: drop duplicates by
`eventId`. Events of one complaint share a partition and arrive in order.

## Not built

- A shared message broker for the live feed across several backend instances
- A Kafka consumer (the backend only produces events)
