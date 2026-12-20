# Backend application

Kotlin and Spring Boot modular monolith for LocalNow.

## Requirements

- Java 21
- Docker with Compose

The Gradle wrapper is included, so a system Gradle installation is not required.

## Run locally

From the repository root:

```bash
docker compose up -d postgres
cd backend
./gradlew bootRun
```

The application health endpoint is available at:

```text
http://localhost:8080/actuator/health
```

Stop the database without deleting its volume:

```bash
docker compose stop postgres
```

## Test

Integration tests start an isolated PostGIS database through Testcontainers:

```bash
./gradlew test
```

## Database migrations

Flyway migrations live in `src/main/resources/db/migration`. Hibernate validates
the mapped schema but does not create or modify it.

### Job history

Authenticated clients can list their own jobs using:

```http
GET /api/v1/jobs?perspective=CUSTOMER&status=ACCEPTED&page=0&size=20
```

- `perspective`: CUSTOMER (default) or PROFESSIONAL; always scoped to the JWT subject.
- `status`: optional JobStatus filter.
- `page`: zero-based; `size`: 1–100, default 20; maximum offset 100000.
- Results are sorted by acceptance time descending, then ID descending.
- The response includes `items`, `page`, `size`, `totalElements`, `totalPages`, and `hasNext`.

### Professional request discovery

`GET /api/v1/service-requests/discover?page=0&size=20` requires a professional profile.
It returns open future requests matching the professional's active categories, service area
(capped at 50 km), weekly availability and time zone. Own requests are excluded.
Results are sorted by requested time and ID; the response uses items, page, size and hasNext.
Exact coordinates, customer identity and free-text descriptions are intentionally omitted.
Distance is an upper bound in whole kilometres. Acceptance rechecks the same eligibility
independently of the top-20 customer candidate search.

### Assigned service request details

`GET /api/v1/jobs/{jobId}/service-request` returns the linked request, including the
description and exact coordinates. The customer retains access to their own request.
The assigned professional has access while the job is accepted, on the way, or in
progress. Other authenticated users and professionals whose jobs have ended receive
HTTP 404. The discovery endpoint continues to omit coordinates.

Acceptances by the same professional are serialized. Active jobs with overlapping
intervals block acceptance with HTTP 409 (`JOB_SCHEDULE_CONFLICT`). A conflict also
excludes the request from professional discovery and the professional from the
customer’s candidate list. Completion or cancellation releases the slot.
An interval ends at its start plus `durationMinutes`; a job can start exactly when
another ends. Duration accepts 1–480 minutes and defaults to 60 when omitted.
Existing requests receive 60 minutes during migration. Candidate search, discovery,
and acceptance require the entire job to fit within one availability window in the
professional's time zone. A job may finish exactly when the window closes.

### Customer request history and cancellation

`GET /api/v1/service-requests?page=0&size=20` lists the authenticated user's own
requests across all statuses, newest first. Pages are zero-based, with a size of
1–100 and a maximum offset of 100,000. The response includes items and pagination metadata.

`POST /api/v1/service-requests/{requestId}/cancel` returns 204 when the owner's
open request is cancelled, 404 for missing or foreign requests, and 409
(`SERVICE_REQUEST_NOT_OPEN`) when the request has already left the open state.
Acceptance and cancellation both update the request only while it is open.
