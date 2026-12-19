package com.selassies.table.repository;

import org.springframework.jdbc.core.JdbcTemplate;

final class IdempotencyLock {

    // Create operations use separate advisory-lock namespaces because table and
    // reservation idempotency records are stored in separate tables.
    static final String RESERVATION_CREATE_NAMESPACE = "reservations:create:";
    static final String TABLE_CREATE_NAMESPACE = "tables:create:";

    private IdempotencyLock() {
    }

    static void acquire(JdbcTemplate jdbc, String namespace, String key) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                statement -> statement.setString(1, namespace + key),
                resultSet -> { });
    }
}
