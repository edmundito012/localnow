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
