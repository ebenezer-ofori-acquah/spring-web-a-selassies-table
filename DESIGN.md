# Selassie's Table API Design

## Current API

The API manages dining tables and reservations. It checks table availability for an
exact date and time. Both create endpoints require `Idempotency-Key`; matching retries
replay the stored create result. PostgreSQL stores application data and reservation
history.

| Method and URI | Behavior | Responses |
| --- | --- | --- |
| `GET /api/tables` | List active tables. | `200 OK` |
| `GET /api/tables/{id}` | Read an active table. | `200 OK`; `400 Bad Request` for an invalid ID; `404 Not Found` if missing or retired. |
| `POST /api/tables` | Create a table using `label`, `seats`, and `area`. Requires `Idempotency-Key`. | `201 Created` with a table body and `Location`; `400` invalid request or key; `409 Conflict` if a key with a recorded success is reused with a different body. |
| `PUT /api/tables/{id}` | Update an active table. | `200 OK`; `400` invalid request or ID; `404` missing or retired table; `409` if the new capacity is below an active reservation's party size. |
| `DELETE /api/tables/{id}` | Retire a table and retain its row for reservation history. | `204 No Content`; `400` invalid ID; `404` missing or already retired table. |
| `GET /api/availability?date={date}&time={time}&partySize={n}` | List active tables with enough seats and no active reservation at that exact slot. This is an availability snapshot, not a hold. | `200 OK` with a possibly empty array; `400 Bad Request` for invalid query values. |
| `GET /api/reservations[?date={date}]` | List active reservations, optionally filtered by date. | `200 OK`; `400` invalid date. |
| `GET /api/reservations/{id}` | Read an active reservation. | `200 OK`; `400` invalid ID; `404` missing or cancelled reservation. |
| `POST /api/reservations` | Create a reservation using `tableId`, `date`, `time`, `partySize`, `guestName`, and `phone`. Requires `Idempotency-Key`. | `201 Created` with a reservation body and `Location`; `400` invalid request or key; `404` missing or retired table; `409` occupied slot, insufficient capacity, or a different body for a key with a recorded success. |
| `PUT /api/reservations/{id}` | Update an active reservation. | `200 OK`; `400` invalid request or ID; `404` missing reservation or table; `409` occupied slot or insufficient capacity. |
| `DELETE /api/reservations/{id}` | Cancel a reservation while retaining its row and history. | `204 No Content`; `400` invalid ID; `404` missing or already cancelled reservation. |

Create responses use absolute `Location` URIs built from the request URI and created
resource ID. A replay returns the stored resource representation and ID, and the
controller builds the corresponding `Location` header. Errors use the shared shape:
`timestamp`, `status`, `error`, `message`, and `fields`.
Unexpected server errors return `500 Internal Server Error` with the same shape and
an empty `fields` map.

OpenAPI documentation is generated from the controller annotations. It is available
at `/v3/api-docs` and through Swagger UI at `/swagger-ui.html`.

## Retry behavior and concurrency

- A missing, blank, or overlong key returns `400` with a field-level error; no
  resource is created.
- The client reuses the same key and request body for a retry. The API returns the
  original successful resource result without creating a second resource.
- Only successfully committed creates are recorded. Validation failures and conflicts
  are not recorded; a retry runs validation and conflict checks again and can succeed
  if the blocking condition has cleared.
- Reusing a key with a recorded successful result and a different request body returns
  `409 Conflict`.
- A cancelled reservation's key continues to replay its original result. A new
  booking attempt uses a new key.
- Table and reservation creates use separate idempotency records and advisory-lock
  namespaces. A key is retained without expiry within its resource type.
- Reservation creation checks the active table under a row lock. Table retirement
  and capacity changes use the same lock. A partial unique index on active
  `(table_id, reservation_date, reservation_time)` is the final guard against a
  duplicate slot.
- A reservation party larger than its selected table returns `409`. A table cannot
  be reduced below the size of an active reservation.
- Availability queries require a positive party size. A request above the largest
  active table capacity returns an empty array without running the slot query.

The reservation write, history event, and idempotency record commit in one
transaction. Reservation creation, updates, and cancellations append field snapshots
to `reservation_history`. Cancellation and table retirement retain their database
rows; normal reads omit cancelled reservations and retired tables.

## PostgreSQL records

`db/schema.sql` creates `dining_tables`, `reservations`, `reservation_history`,
`idempotency_records`, and `table_idempotency_records`, and inserts sample table
and reservation data. Idempotency records store request fingerprints and typed
response fields. The active-slot unique index applies only while `cancelled_at IS NULL`.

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
        char request_fingerprint
        bigint reservation_id FK
        bigint response_table_id
        date response_date
        time response_time
    }
    TABLE_IDEMPOTENCY_RECORDS {
        varchar idempotency_key PK
        char request_fingerprint
        bigint table_id FK
        varchar response_label
        int response_seats
        varchar response_area
    }

    DINING_TABLES ||--o{ RESERVATIONS : assigned_to
    RESERVATIONS ||--o{ RESERVATION_HISTORY : records
    RESERVATIONS ||--o{ IDEMPOTENCY_RECORDS : replay_record
    DINING_TABLES ||--o{ TABLE_IDEMPOTENCY_RECORDS : replay_record
```

The active-slot partial unique index covers `(table_id, reservation_date,
reservation_time)` only for rows where `cancelled_at IS NULL`. The diagram shows
foreign-key relationships; it does not depict that unique index.

## Improvement rationale: table availability lookup

The `GET /api/availability` endpoint lets the booking app check which active tables
can fit a party and have no reservation at the requested date and time. This helps a
diner choose an available table before submitting a reservation and avoids predictable
conflicts caused by selecting a table that is already occupied or too small.

The result is a snapshot, not a reservation or hold. Another request can book the
table after the lookup, so `POST /api/reservations` remains authoritative and returns
`409 Conflict` if the slot is no longer available. Keeping availability separate from
reservation creation also gives a future waitlist a clear way to identify full slots
without changing the reservation create contract.

## Waitlist extension feature

Availability is a snapshot; the reservation create endpoint remains authoritative
and can return `409 Conflict` if another request takes the slot first. A future
waitlist can queue diners for unavailable slots and use the same table, slot, and
reservation records without changing the create contract.
