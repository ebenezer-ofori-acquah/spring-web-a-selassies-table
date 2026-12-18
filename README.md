# Selassie's Table: Reservations API

Starter repository for the **Spring Web Fundamentals** applied lab. Read the lab
brief alongside this repository; it explains the business, what you must deliver,
and how your work is assessed.

## What this is

The working, layered Spring Boot API (Spring Boot 4.1, JDK 21) that Selassie's Table's
booking app uses today: controller, service and repository layers, request and response
DTOs with validation, and a global error handler. It stores data in memory.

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

