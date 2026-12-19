# Reservation API Design

## Resource and contract

A reservation assigns a party to one active table for a date and time. The existing
CRUD routes remain; controllers exchange request/response DTOs, not entities.

| Method and URI | Behavior | Responses |
| --- | --- | --- |
| `POST /api/reservations` | Create using `tableId`, `date`, `time`, `partySize`, `guestName`, and `phone`. `Idempotency-Key` is required. | `201` with body and absolute `Location`; `400` missing/invalid key or request; `404` missing/retired table; `409` occupied slot, insufficient capacity, or key/body mismatch. |
| `GET /api/reservations[?date=YYYY-MM-DD]` | List active reservations, optionally by date. | `200`; `400` invalid date. |
| `GET /api/reservations/{id}` | Read an active reservation. | `200`; `400` invalid ID; `404` missing/cancelled reservation. |
| `PUT /api/reservations/{id}` | Update an active reservation. | `200`; `400` invalid input/ID; `404` missing reservation/table; `409` occupied slot or insufficient capacity. |
| `DELETE /api/reservations/{id}` | Cancel while retaining the record and history. | `204`; `400` invalid ID; `404` missing/already-cancelled reservation. |
| `GET /api/availability?date=…&time=…&partySize=…` | Return active tables with enough seats and no active reservation for that exact slot. This is a snapshot, not a hold. | `200` with a possibly empty array; `400` invalid query. |
| `/api/tables` CRUD | Existing table operations remain available. Table updates that would make an active booking exceed capacity return `409`. | `200`/`201`/`204` on success; `400` invalid input/ID; `404` missing/retired table; `409` capacity conflict or idempotency-key/body mismatch. |

Error responses use the shared shape: `timestamp`, `status`, `error`, `message`,
and `fields`. `POST /api/tables` also requires an `Idempotency-Key`.
Create responses use absolute `Location` URIs built from the incoming request.

## Retries, capacity, and concurrency

- **Missing, blank, or overlong key:** return `400` with a field-level error; do
  not create a resource.
- **Same key and same body:** return the original `201`, reservation body, and
  `Location`; do not create another reservation. This remains true if that
  reservation was later cancelled.
- **Same key and different body:** return `409`; do not create or change a
  reservation.
- **New booking after cancellation:** use a new key. Reusing the original key
  replays the original response, including if its reservation was later cancelled.
- **Concurrent requests:** a transaction locks the active table row while checking
  capacity and creating/updating a reservation. Table retirement and capacity
  changes use the same row lock. A partial unique index on active
  `(table_id, reservation_date, reservation_time)` remains the final slot guard.
- A party larger than the selected table is rejected with `409`. A table cannot
  be reduced below the size of an active reservation.

PostgreSQL commits a reservation, its history event, and any keyed idempotency
record in one transaction. Reservation creates, updates, and cancellations append
snapshots to `reservation_history`; cancelled rows are retained. Table and
reservation idempotency records are stored separately and retained without expiry.

## Rationale and future change

Required keys give every create attempt an identity, enabling exact replay without
mistaking a new booking after cancellation for a retry. `409` represents a valid
request that conflicts with current table/slot state, `400` invalid input or a
missing key, `404` missing resources, and `201` successful creation.
The availability route is the functional improvement: clients can avoid predictable
conflicts, while the reservation create route remains authoritative. A future
waitlist can be added as a separate resource that uses the same slot and
reservation model without changing the create contract.
