# Selassie's Table: Reservations API

Applied lab project for **Spring Web Fundamentals**. It extends Selassie's Table's
layered Spring Boot API for dining tables and reservations with reliable reservation
creation that handles retries and occupied time slots.

## What this is

The project starts with the layered API used by Selassie's Table's booking app. The
lab focuses on building reservation reliability while keeping the existing table and
reservation operations available.

## Running it

Needs JDK 21 and Maven.

```bash
mvn spring-boot:run      # starts the API on http://localhost:8080
mvn test                 # runs the existing tests
```

## PostgreSQL setup

Start the PostgreSQL server from Windows Services. Create the database and apply the schema from the repository root:

```powershell
createdb -U postgres selassies_table
psql -U postgres -d selassies_table -f db/schema.sql
```

In pgAdmin, connect to the server, create `selassies_table`, then open its Query Tool and execute `db/schema.sql`. Use `.env.example` as the template for environment variables in your shell or IDE run configuration; Spring does not load it automatically.

The API description is at `http://localhost:8080/swagger-ui.html`.

## The endpoints today

| Method | Path | What it does |
| --- | --- | --- |
| GET | `/api/tables` | List the tables |
| GET | `/api/tables/{id}` | Fetch one table |
| POST | `/api/tables` | Add a table |
| PUT | `/api/tables/{id}` | Change a table |
| DELETE | `/api/tables/{id}` | Remove a table |
| GET | `/api/reservations` | List reservations (optional `?date=YYYY-MM-DD`) |
| GET | `/api/reservations/{id}` | Fetch one reservation |
| POST | `/api/reservations` | Make a reservation |
| PUT | `/api/reservations/{id}` | Change a reservation |
| DELETE | `/api/reservations/{id}` | Cancel a reservation |

The booking app depends on these endpoints, and the existing tests describe how they
behave today

Both `POST /api/tables` and `POST /api/reservations` require an
`Idempotency-Key` header. Clients should create a new key for each create attempt
and reuse it with the same request body when retrying. A matching retry returns the
original `201` response; reusing a key with a different body returns `409 Conflict`.
Without a key, a create request returns `400 Bad Request`.

## Test coverage

The integration tests cover the existing CRUD behavior, validation and not-found
responses, capacity conflicts, reservation history, occupied reservation slots,
keyed replay, and key reuse with a different request body for both create endpoints.
They also cover concurrent retries with the same key and a reservation racing with
table retirement. They require PostgreSQL with `db/schema.sql` applied. They do not
simulate process crashes or network loss.

