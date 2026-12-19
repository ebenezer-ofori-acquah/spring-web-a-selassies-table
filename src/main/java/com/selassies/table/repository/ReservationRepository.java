package com.selassies.table.repository;

import com.selassies.table.exception.NotFoundException;
import com.selassies.table.model.Reservation;
import com.selassies.table.model.ReservationSnapshot;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

@Repository
public class ReservationRepository implements IdempotencyStore<ReservationSnapshot> {

    private static final RowMapper<StoredResult<ReservationSnapshot>> IDEMPOTENCY_ROW_MAPPER = (rs, rowNum) ->
            new StoredResult<>(
                    rs.getString("request_fingerprint"),
                    new ReservationSnapshot(
                            rs.getLong("reservation_id"),
                            rs.getLong("response_table_id"),
                            rs.getDate("response_date").toLocalDate(),
                            rs.getTime("response_time").toLocalTime(),
                            rs.getInt("response_party_size"),
                            rs.getString("response_guest_name"),
                            rs.getString("response_phone")));

    private static final RowMapper<Reservation> RESERVATION_ROW_MAPPER = (rs, rowNum) ->
            new Reservation(
                    rs.getLong("id"),
                    rs.getLong("table_id"),
                    rs.getDate("reservation_date").toLocalDate(),
                    rs.getTime("reservation_time").toLocalTime(),
                    rs.getInt("party_size"),
                    rs.getString("guest_name"),
                    rs.getString("phone"));

    private final JdbcTemplate jdbc;

    public ReservationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Reservation> findAll() {
        return jdbc.query("""
                SELECT id, table_id, reservation_date, reservation_time,
                       party_size, guest_name, phone
                FROM reservations
                WHERE cancelled_at IS NULL
                ORDER BY id
                """, RESERVATION_ROW_MAPPER);
    }

    public List<Reservation> findByDate(LocalDate date) {
        return jdbc.query("""
                SELECT id, table_id, reservation_date, reservation_time,
                       party_size, guest_name, phone
                FROM reservations
                WHERE reservation_date = ? AND cancelled_at IS NULL
                ORDER BY id
                """, RESERVATION_ROW_MAPPER, date);
    }

    public Optional<Reservation> findById(Long id) {
        return jdbc.query("""
                SELECT id, table_id, reservation_date, reservation_time,
                       party_size, guest_name, phone
                FROM reservations
                WHERE id = ? AND cancelled_at IS NULL
                """, RESERVATION_ROW_MAPPER, id).stream().findFirst();
    }

    @Override
    public void lockIdempotencyKey(String key) {
        IdempotencyLock.acquire(jdbc, IdempotencyLock.RESERVATION_CREATE_NAMESPACE, key);
    }

    @Override
    public Optional<StoredResult<ReservationSnapshot>> findIdempotencyRecord(String key) {
        return jdbc.query("""
                SELECT request_fingerprint,
                       reservation_id,
                       response_table_id,
                       response_date,
                       response_time,
                       response_party_size,
                       response_guest_name,
                       response_phone
                FROM idempotency_records
                WHERE idempotency_key = ?
                """, IDEMPOTENCY_ROW_MAPPER, key).stream().findFirst();
    }

    public Reservation save(Reservation reservation) {
        if (reservation.getId() == null) {
            Long id = jdbc.queryForObject("""
                    INSERT INTO reservations
                        (table_id, reservation_date, reservation_time, party_size, guest_name, phone)
                    VALUES (?, ?, ?, ?, ?, ?)
                    RETURNING id
                    """, Long.class,
                    reservation.getTableId(),
                    reservation.getDate(),
                    reservation.getTime(),
                    reservation.getPartySize(),
                    reservation.getGuestName(),
                    reservation.getPhone());
            Reservation saved = withId(reservation, id);
            insertHistory(saved, "CREATED");
            return saved;
        }

        int updated = jdbc.update("""
                UPDATE reservations
                SET table_id = ?, reservation_date = ?, reservation_time = ?,
                    party_size = ?, guest_name = ?, phone = ?, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND cancelled_at IS NULL
                """,
                reservation.getTableId(),
                reservation.getDate(),
                reservation.getTime(),
                reservation.getPartySize(),
                reservation.getGuestName(),
                reservation.getPhone(),
                reservation.getId());
        if (updated == 0) {
            throw new NotFoundException("Reservation " + reservation.getId() + " not found");
        }

        insertHistory(reservation, "UPDATED");
        return reservation;
    }

    public boolean cancelById(Long id) {
        Optional<Reservation> existing = jdbc.query("""
                SELECT id, table_id, reservation_date, reservation_time,
                       party_size, guest_name, phone
                FROM reservations
                WHERE id = ? AND cancelled_at IS NULL
                FOR UPDATE
                """, RESERVATION_ROW_MAPPER, id).stream().findFirst();
        if (existing.isEmpty()) {
            return false;
        }

        int cancelled = jdbc.update("""
                UPDATE reservations
                SET cancelled_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND cancelled_at IS NULL
                """, id);
        if (cancelled > 0) {
            insertHistory(existing.get(), "CANCELLED");
            return true;
        }
        return false;
    }

    @Override
    public void saveIdempotencyRecord(String key, String fingerprint, ReservationSnapshot snapshot) {
        jdbc.update("""
                INSERT INTO idempotency_records
                    (idempotency_key, request_fingerprint, reservation_id,
                     response_table_id, response_date, response_time, response_party_size,
                     response_guest_name, response_phone)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                key,
                fingerprint,
                snapshot.id(),
                snapshot.tableId(),
                snapshot.date(),
                snapshot.time(),
                snapshot.partySize(),
                snapshot.guestName(),
                snapshot.phone());
    }

    private void insertHistory(Reservation reservation, String eventType) {
        jdbc.update("""
                INSERT INTO reservation_history
                    (reservation_id, event_type, reservation_snapshot)
                VALUES (?, ?, jsonb_build_object(
                    'id', ?, 'tableId', ?, 'date', ?, 'time', ?, 'partySize', ?,
                    'guestName', ?, 'phone', ?
                ))
                """,
                reservation.getId(),
                eventType,
                reservation.getId(),
                reservation.getTableId(),
                reservation.getDate(),
                reservation.getTime(),
                reservation.getPartySize(),
                reservation.getGuestName(),
                reservation.getPhone());
    }

    private Reservation withId(Reservation reservation, Long id) {
        return new Reservation(id, reservation.getTableId(), reservation.getDate(),
                reservation.getTime(), reservation.getPartySize(),
                reservation.getGuestName(), reservation.getPhone());
    }

}
