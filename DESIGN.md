# Retry-Safe Reservation API Design

## Purpose

A reliable reservation flow is added to the existing API. A diner selects a table, date, time, and party size. The API creates at most one reservation for a retried request and clearly reports when a table slot is unavailable.

The API already has `POST /api/reservations`. That URI is retained and accepts an `Idempotency-Key` header. The header is optional for compatibility with existing callers; callers that need exact retry replay send a key and reuse it with the identical request body. The existing table and reservation endpoints remain available.

## Resource and endpoints

A reservation represents a party assigned to a table for a date and time.

| Method and URI | Purpose | Successful response |
| --- | --- | --- |
| `POST /api/reservations` | A reservation is created. The request may include `Idempotency-Key` and uses the existing reservation fields: `tableId`, `date`, `time`, `partySize`, `guestName`, and `phone`. | `201 Created`, reservation body, and `Location: /api/reservations/{id}` |
| `GET /api/reservations` | List reservations, with the existing optional date filter. | `200 OK` |
| `GET /api/reservations/{id}` | Read a reservation. | `200 OK` |

The create response uses the reservation representation and ID already used by the API. Entities remain behind the controller boundary; request and response DTOs represent the HTTP contract.

`POST /api/tables` also accepts an optional `Idempotency-Key`. A matching key and
body replay the original table response; reusing a key with a different body returns
`409 Conflict`. Table and reservation keys are stored separately and are scoped to
their respective create endpoints.

## Status codes

| Status | Meaning |
| --- | --- |
| `201 Created` | A reservation was created, or a matching retry received the original successful result. The response includes the reservation body and its `Location` header. |
| `400 Bad Request` | The header is malformed or too long, or request data is missing or invalid. The existing error shape is returned with field-level details for invalid request fields. |
| `404 Not Found` | The requested table does not exist or has been retired. |
| `409 Conflict` | The table is already reserved for that date and time, or an idempotency key was reused with a different request body. |
| `500 Internal Server Error` | An unexpected server error occurred. The client retries with the same key and request body. |

## Idempotency and concurrent requests

Clients using exact retry replay generate an `Idempotency-Key` for one booking attempt and reuse that key and the identical request body for every retry. The server stores the key, a representation of the request body, and the result associated with the attempt.

- **Same key and same body:** The original successful status, reservation body, and `Location` are returned. No second reservation is created.
- **Same key and different body:** `409 Conflict` is returned. No reservation is created or changed.
- **Different keys for the same table and slot:** At most one request creates the reservation. Other requests for that occupied slot receive `409 Conflict`.
- **Concurrent requests with the same key and body:** They resolve to one reservation and return that reservation's result.
- **Retry after an uncertain outcome:** The client sends the same key and body. If the original request committed, replay its result; if it did not commit, process the request. Never create a second reservation for that attempt.
- **No key:** Preserve compatibility with callers that omit the header. The active-slot uniqueness constraint prevents a duplicate; after a committed create, a retry without a key receives `409 Conflict` rather than the original success response.

Reservation creation, its history event, and its idempotency result are committed atomically with slot-conflict enforcement. The key is retained durably for as long as retries of that attempt are expected to be recognized. The brief does not define a key expiry period, so no expiry period is set.

## PostgreSQL data model

PostgreSQL is used as the durable store for the service. The model below supports the existing table and reservation operations, idempotent creation, slot conflict detection, and retained reservation history.

- **`dining_tables`**: `id` primary key, `label`, `seats`, `area`, and nullable `retired_at`. Table rows are retained when removed from service so historical reservations keep their table reference and table details. Retired tables are excluded from normal table reads, and new reservations for them are rejected as not found.
- **`reservations`**: `id` primary key, `table_id` foreign key to `dining_tables`, `reservation_date`, `reservation_time`, `party_size`, `guest_name`, `phone`, and nullable `cancelled_at`. Uniqueness is enforced for active reservations on `(table_id, reservation_date, reservation_time)` with a partial unique index where `cancelled_at IS NULL`. Updates satisfy the same constraint. A uniqueness conflict maps to `409 Conflict`.
- **`reservation_history`**: append-only record for each reservation creation, update, and cancellation. Each record includes reservation ID, event type, event time, and a snapshot of the reservation fields so a disputed booking can be reconstructed after later changes.
- **`idempotency_records`**: `idempotency_key` primary key, request fingerprint, reservation ID foreign key, stored response body and `Location`, and creation time. A matching key and fingerprint returns the stored successful result; a matching key with a different fingerprint maps to `409 Conflict`.

```mermaid
erDiagram
    DINING_TABLES {
        bigint id PK
        varchar label
        int seats
        varchar area
        timestamp retired_at
    }
    RESERVATIONS {
        bigint id PK
        bigint table_id FK
        date reservation_date
        time reservation_time
        int party_size
        varchar guest_name
        varchar phone
        timestamp cancelled_at
    }
    RESERVATION_HISTORY {
        bigint id PK
        bigint reservation_id FK
        varchar event_type
        timestamp event_time
        jsonb reservation_snapshot
    }
    IDEMPOTENCY_RECORDS {
        varchar idempotency_key PK
        varchar request_fingerprint
        bigint reservation_id FK
        int response_status
        jsonb response_body
        varchar location
        timestamp created_at
    }

    DINING_TABLES ||--o{ RESERVATIONS : has
    RESERVATIONS ||--o{ RESERVATION_HISTORY : records
    RESERVATIONS ||--o| IDEMPOTENCY_RECORDS : created_by
```

The relationships above are enforced with foreign keys. `idempotency_records.idempotency_key` is a unique primary key, and a partial unique index is defined on active reservations for `(table_id, reservation_date, reservation_time)`. The latter allows a cancelled reservation's slot to be booked again while retaining the cancelled row and its history.

The slot constraint covers an exact table, date, and time match. The brief does not define reservation duration or overlapping time ranges, so interval-overlap checks are outside this design.

## Persistence and reservation history

The repositories now use PostgreSQL through JDBC rather than in-memory maps. This provides durable records, foreign keys, transactions, and database-enforced slot uniqueness across application instances. Keeping reservations, history, and idempotency records in one database lets a transaction commit the booking and its retry result together.

In PostgreSQL, reservation creation, its history event, and its idempotency record are committed in one transaction. Database uniqueness constraints provide the final protection against concurrent requests, including requests handled by different application instances. Updates and cancellations append history in the same transaction. The existing reservation delete operation sets `cancelled_at` and appends a cancellation event; normal reads and lists continue to treat the reservation as deleted while retaining its history. Retiring a table retains its row for historical references.

## Rationale and future waitlist

The idempotency key identifies one client booking attempt, so retries after a timeout can return the original result instead of creating duplicates. PostgreSQL transactions and database-enforced uniqueness keep the reservation, history event, idempotency result, and slot decision consistent when requests overlap or the application restarts. PostgreSQL is the best fit for this use case because one durable relational store can enforce the required relationships and uniqueness while committing the booking outcome atomically. `409 Conflict` tells clients the requested slot is occupied or the key was reused inconsistently; `400`, `404`, and `201` distinguish invalid input, a missing table, and a successful create.

The reservation remains the core resource, and availability is decided for a table and time slot. A future waitlist can queue requests for unavailable slots and offer them if a slot opens, using the same reservation and slot concepts without changing this create contract.
