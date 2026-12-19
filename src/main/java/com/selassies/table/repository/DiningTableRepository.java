package com.selassies.table.repository;

import com.selassies.table.exception.NotFoundException;
import com.selassies.table.dto.TableResponse;
import com.selassies.table.model.DiningTable;
import com.selassies.table.dto.TableResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class DiningTableRepository {

    private static final RowMapper<DiningTable> TABLE_ROW_MAPPER = (rs, rowNum) ->
            new DiningTable(
                    rs.getLong("id"),
                    rs.getString("label"),
                    rs.getInt("seats"),
                    rs.getString("area"));

    private static final RowMapper<TableIdempotencyRecord> IDEMPOTENCY_ROW_MAPPER = (rs, rowNum) ->
            new TableIdempotencyRecord(
                    rs.getString("request_fingerprint"),
                    new TableResponse(
                            rs.getLong("response_id"),
                            rs.getString("response_label"),
                            rs.getInt("response_seats"),
                            rs.getString("response_area")),
                    rs.getString("location"));

    private final JdbcTemplate jdbc;

    public DiningTableRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<DiningTable> findAll() {
        return jdbc.query("""
                SELECT id, label, seats, area
                FROM dining_tables
                WHERE retired_at IS NULL
                ORDER BY id
                """, TABLE_ROW_MAPPER);
    }

    public Optional<DiningTable> findById(Long id) {
        return jdbc.query("""
                SELECT id, label, seats, area
                FROM dining_tables
                WHERE id = ? AND retired_at IS NULL
                """, TABLE_ROW_MAPPER, id).stream().findFirst();
    }

    public boolean existsById(Long id) {
        Boolean exists = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM dining_tables WHERE id = ? AND retired_at IS NULL
                )
                """, Boolean.class, id);
        return Boolean.TRUE.equals(exists);
    }

    public void lockIdempotencyKey(String key) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                statement -> statement.setString(1, "tables:create:" + key),
                resultSet -> { });
    }

    public Optional<TableIdempotencyRecord> findIdempotencyRecord(String key) {
        return jdbc.query("""
                SELECT request_fingerprint,
                       (response_body ->> 'id')::bigint AS response_id,
                       response_body ->> 'label' AS response_label,
                       (response_body ->> 'seats')::integer AS response_seats,
                       response_body ->> 'area' AS response_area,
                       location
                FROM table_idempotency_records
                WHERE idempotency_key = ?
                """, IDEMPOTENCY_ROW_MAPPER, key).stream().findFirst();
    }

    public DiningTable save(DiningTable table) {
        if (table.getId() == null) {
            Long id = jdbc.queryForObject("""
                    INSERT INTO dining_tables (label, seats, area)
                    VALUES (?, ?, ?)
                    RETURNING id
                    """, Long.class, table.getLabel(), table.getSeats(), table.getArea());
            return new DiningTable(id, table.getLabel(), table.getSeats(), table.getArea());
        }

        int updated = jdbc.update("""
                UPDATE dining_tables
                SET label = ?, seats = ?, area = ?
                WHERE id = ? AND retired_at IS NULL
                """, table.getLabel(), table.getSeats(), table.getArea(), table.getId());
        if (updated == 0) {
            throw new NotFoundException("Table " + table.getId() + " not found");
        }
        return table;
    }

    public void deleteById(Long id) {
        jdbc.update("""
                UPDATE dining_tables
                SET retired_at = CURRENT_TIMESTAMP
                WHERE id = ? AND retired_at IS NULL
                """, id);
    }

    public void saveIdempotencyRecord(String key, String fingerprint,
                                      TableResponse response, String location) {
        jdbc.update("""
                INSERT INTO table_idempotency_records
                    (idempotency_key, request_fingerprint, table_id,
                     response_status, response_body, location)
                VALUES (?, ?, ?, 201, jsonb_build_object(
                    'id', ?, 'label', ?, 'seats', ?, 'area', ?
                ), ?)
                """,
                key,
                fingerprint,
                response.id(),
                response.id(),
                response.label(),
                response.seats(),
                response.area(),
                location);
    }

    public record TableIdempotencyRecord(String requestFingerprint, TableResponse response, String location) {
    }
}
