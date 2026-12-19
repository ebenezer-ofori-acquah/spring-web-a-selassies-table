# Selassie's Table: Reservations API

Applied lab project for **Spring Web Fundamentals**. A Spring Boot REST API for managing restaurant tables and reservations. It provides table availability checks, retry-safe creation for tables and reservations, and durable reservation history in PostgreSQL. The API contract and design rationale are documented in [DESIGN.md](DESIGN.md).

## Running it

Requires JDK 21 and Maven.

```bash
mvn spring-boot:run      # starts the API on http://localhost:8080
mvn test                 # runs the existing tests
```

## PostgreSQL setup

Start the PostgreSQL server. For a new database, create it and apply the schema from the repository root:

```powershell
createdb -U postgres selassies_table
psql -U postgres -d selassies_table -f db/schema.sql
```

In pgAdmin, connect to the server, create `selassies_table`, then open its Query Tool and execute `db/schema.sql`. Use `.env.example` as the template for environment variables in your shell or IDE run configuration; Spring does not load it automatically.

OpenAPI JSON is available at `http://localhost:8080/v3/api-docs`; Swagger UI is at `http://localhost:8080/swagger-ui.html`.

## Current HTTP endpoints

| Method | Path | What it does |
| --- | --- | --- |
| GET | `/api/tables` | List active tables |
| GET | `/api/tables/{id}` | Fetch one active table |
| POST | `/api/tables` | Add a table (`Idempotency-Key` required) |
| PUT | `/api/tables/{id}` | Change a table |
| DELETE | `/api/tables/{id}` | Retire a table and retain its row for reservation history |
| GET | `/api/availability?date=...&time=...&partySize=...` | Find tables available for a slot and party size |
| GET | `/api/reservations` | List active reservations (optional `?date=YYYY-MM-DD`) |
| GET | `/api/reservations/{id}` | Fetch one reservation |
| POST | `/api/reservations` | Make a reservation (`Idempotency-Key` required) |
| PUT | `/api/reservations/{id}` | Change a reservation |
| DELETE | `/api/reservations/{id}` | Cancel a reservation |

These routes are the current HTTP API. Table retirement and reservation cancellation
retain their database rows for reservation history.

Both `POST /api/tables` and `POST /api/reservations` require an
`Idempotency-Key` header. Clients should create a new key for each create attempt
and reuse it with the same request body when retrying. A matching retry returns the
same created-resource body with `201 Created` and its `Location` header; reusing a key
that already identifies a successful create with a different body returns `409 Conflict`.
Only successful creates are replayed; a retry after a failed create runs the validation
and conflict checks again. Without a key, a create request returns `400 Bad Request`.

## Test coverage

`TableApiTest` and `ReservationApiTest` cover CRUD behavior, validation and not-found
responses, availability, capacity and slot conflicts, history, keyed replay, key reuse
with a different body, concurrent retries, and a reservation racing with table
retirement. They require PostgreSQL with `db/schema.sql` applied.
