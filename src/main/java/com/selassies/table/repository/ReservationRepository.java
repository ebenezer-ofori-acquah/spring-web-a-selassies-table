package com.selassies.table.repository;

import com.selassies.table.dto.ReservationResponse;
import com.selassies.table.exception.NotFoundException;
import com.selassies.table.model.Reservation;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

@Repository
public class ReservationRepository {

    private static final RowMapper<IdempotencyRecord> IDEMPOTENCY_ROW_MAPPER = (rs, rowNum) ->
            new IdempotencyRecord(
                    rs.getString("request_fingerprint"),
                    new ReservationResponse(
                            rs.getLong("response_id"),
                            rs.getLong("response_table_id"),
                            rs.getDate("response_date").toLocalDate(),
                            rs.getTime("response_time").toLocalTime(),
                            rs.getInt("response_party_size"),
                            rs.getString("response_guest_name"),
                            rs.getString("response_phone")),
                    rs.getString("location"));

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

    public void lockIdempotencyKey(String key) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                statement -> statement.setString(1, key),
                resultSet -> { });
    }

    public Optional<IdempotencyRecord> findIdempotencyRecord(String key) {
        return jdbc.query("""
                SELECT request_fingerprint,
                       (response_body ->> 'id')::bigint AS response_id,
                       (response_body ->> 'tableId')::bigint AS response_table_id,
                       (response_body ->> 'date')::date AS response_date,
                       (response_body ->> 'time')::time AS response_time,
                       (response_body ->> 'partySize')::integer AS response_party_size,
                       response_body ->> 'guestName' AS response_guest_name,
                       response_body ->> 'phone' AS response_phone,
                       location
                FROM idempotency_records
                WHERE idempotency_key = ?
                """, IDEMPOTENCY_ROW_MAPPER, key).stream().findFirst();
    }

    @Transactional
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

    @Transactional
    public void deleteById(Long id) {
        Optional<Reservation> existing = jdbc.query("""
                SELECT id, table_id, reservation_date, reservation_time,
                       party_size, guest_name, phone
                FROM reservations
                WHERE id = ? AND cancelled_at IS NULL
                FOR UPDATE
                """, RESERVATION_ROW_MAPPER, id).stream().findFirst();
        if (existing.isEmpty()) {
            return;
        }

        int cancelled = jdbc.update("""
                UPDATE reservations
                SET cancelled_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND cancelled_at IS NULL
                """, id);
        if (cancelled > 0) {
            insertHistory(existing.get(), "CANCELLED");
        }
    }

    public void saveIdempotencyRecord(String key, String fingerprint,
                                      ReservationResponse response, String location) {
        jdbc.update("""
                INSERT INTO idempotency_records
                    (idempotency_key, request_fingerprint, reservation_id,
                     response_status, response_body, location)
                VALUES (?, ?, ?, 201, jsonb_build_object(
                    'id', ?, 'tableId', ?, 'date', ?, 'time', ?, 'partySize', ?,
                    'guestName', ?, 'phone', ?
                ), ?)
                """,
                key,
                fingerprint,
                response.id(),
                response.id(),
                response.tableId(),
                response.date(),
                response.time(),
                response.partySize(),
                response.guestName(),
                response.phone(),
                location);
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

    public record IdempotencyRecord(String requestFingerprint, ReservationResponse response, String location) {
    }
}
