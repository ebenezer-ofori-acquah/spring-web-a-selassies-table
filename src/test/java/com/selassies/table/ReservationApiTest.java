package com.selassies.table;

import com.selassies.table.repository.DiningTableRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// The current contract for reservations. These tests must stay green.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ReservationApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DiningTableRepository tables;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private static final String BODY = """
            {"tableId":3,"date":"2026-12-24","time":"19:30","partySize":3,
             "guestName":"Yaa Boateng","phone":"0209988776"}
            """;

    @Test
    void listsReservations() throws Exception {
        mockMvc.perform(get("/api/reservations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(greaterThanOrEqualTo(2)));
    }

    @Test
    void listsReservationsForADate() throws Exception {
        mockMvc.perform(get("/api/reservations").param("date", "2026-12-12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(get("/api/reservations").param("date", "2026-12-13"))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void createsAReservation() throws Exception {
        mockMvc.perform(reservationPost(BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location",
                        matchesPattern("http://localhost(?::\\d+)?/api/reservations/\\d+")))
                .andExpect(jsonPath("$.tableId").value(3))
                .andExpect(jsonPath("$.guestName").value("Yaa Boateng"));
    }

    @Test
    void replaysTheOriginalReservationForTheSameKeyAndBody() throws Exception {
        String key = "reservation-retry-" + UUID.randomUUID();
        String body = """
                {"tableId":3,"date":"2034-06-18","time":"19:15","partySize":2,
                 "guestName":"Retry Guest","phone":"+233 20 123 4567"}
                """;

        MvcResult first = mockMvc.perform(post("/api/reservations")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        MvcResult retry = mockMvc.perform(post("/api/reservations")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();

        assertEquals(first.getResponse().getContentAsString(), retry.getResponse().getContentAsString());
        assertEquals(first.getResponse().getHeader("Location"), retry.getResponse().getHeader("Location"));
        assertTrue(first.getResponse().getHeader("Location").startsWith("http://localhost"));
        assertEquals(1, jdbc.queryForObject(
                """
                SELECT COUNT(*) FROM reservations
                WHERE table_id = ? AND reservation_date = ? AND reservation_time = ?
                  AND cancelled_at IS NULL
                """,
                Integer.class, 3L, java.time.LocalDate.of(2034, 6, 18),
                java.time.LocalTime.of(19, 15)));

        mockMvc.perform(post("/api/reservations")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("Retry Guest", "Different Guest")))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsAnotherKeyForAnOccupiedSlot() throws Exception {
        String body = """
                {"tableId":3,"date":"2034-06-19","time":"19:15","partySize":2,
                 "guestName":"First Guest","phone":"0201234567"}
                """;
        mockMvc.perform(post("/api/reservations")
                        .header("Idempotency-Key", "slot-first-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/reservations")
                        .header("Idempotency-Key", "slot-second-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("First Guest", "Second Guest")))
                .andExpect(status().isConflict());
    }

    @Test
    void requiresAnIdempotencyKeyToCreateAReservation() throws Exception {
        mockMvc.perform(post("/api/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['Idempotency-Key']").value("Required header is missing"));
        mockMvc.perform(post("/api/reservations")
                        .header("Idempotency-Key", " ")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['Idempotency-Key']").exists());
        mockMvc.perform(post("/api/reservations")
                        .header("Idempotency-Key", "x".repeat(256))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['Idempotency-Key']").exists());

        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM reservations
                WHERE table_id = 3 AND reservation_date = DATE '2026-12-24'
                  AND reservation_time = TIME '19:30' AND cancelled_at IS NULL
                """, Integer.class));
    }

    @Test
    void keyedRetryAfterCancellationReplaysOriginalAndNewKeyCanRebook() throws Exception {
        String body = """
                {"tableId":3,"date":"2035-06-25","time":"19:15","partySize":2,
                 "guestName":"Keyed Guest","phone":"0201234567"}
                """;
        String key = "cancelled-retry-" + UUID.randomUUID();
        MvcResult original = mockMvc.perform(post("/api/reservations")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        Long originalId = jdbc.queryForObject("""
                SELECT id FROM reservations
                WHERE table_id = 3 AND reservation_date = DATE '2035-06-25'
                  AND reservation_time = TIME '19:15' AND cancelled_at IS NULL
                """, Long.class);

        mockMvc.perform(delete("/api/reservations/" + originalId)).andExpect(status().isNoContent());
        MvcResult retry = mockMvc.perform(post("/api/reservations")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        assertEquals(original.getResponse().getContentAsString(), retry.getResponse().getContentAsString());
        assertEquals(original.getResponse().getHeader("Location"), retry.getResponse().getHeader("Location"));

        mockMvc.perform(post("/api/reservations")
                        .header("Idempotency-Key", "new-booking-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());
        Long newId = jdbc.queryForObject("""
                SELECT id FROM reservations
                WHERE table_id = 3 AND reservation_date = DATE '2035-06-25'
                  AND reservation_time = TIME '19:15' AND cancelled_at IS NULL
                """, Long.class);
        assertNotEquals(originalId, newId);
        assertEquals(2, jdbc.queryForObject("""
                SELECT COUNT(*) FROM reservations
                WHERE table_id = 3 AND reservation_date = DATE '2035-06-25'
                  AND reservation_time = TIME '19:15'
                """, Integer.class));
    }

    @Test
    void rejectsPartySizesThatExceedTableCapacityOnCreateAndUpdate() throws Exception {
        String body = """
                {"tableId":1,"date":"2035-06-19","time":"19:15","partySize":3,
                 "guestName":"Too Many Guests","phone":"0201234567"}
                """;
        mockMvc.perform(reservationPost(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Party size exceeds the selected table's capacity"));

        String updateBody = body.replace("2035-06-19", "2035-06-20");
        mockMvc.perform(put("/api/reservations/2").contentType(MediaType.APPLICATION_JSON).content(updateBody))
                .andExpect(status().isConflict());
    }

    @Test
    void recordsReservationHistoryForCreateUpdateAndCancellation() throws Exception {
        String body = """
                {"tableId":3,"date":"2035-06-21","time":"19:15","partySize":2,
                 "guestName":"History Guest","phone":"0201234567"}
                """;
        mockMvc.perform(reservationPost(body))
                .andExpect(status().isCreated());
        Long reservationId = jdbc.queryForObject("""
                SELECT id FROM reservations
                WHERE table_id = 3 AND reservation_date = DATE '2035-06-21'
                  AND reservation_time = TIME '19:15' AND cancelled_at IS NULL
                """, Long.class);

        mockMvc.perform(put("/api/reservations/" + reservationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("History Guest", "Updated Guest")))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/reservations/" + reservationId)).andExpect(status().isNoContent());

        assertEquals(java.util.List.of("CREATED", "UPDATED", "CANCELLED"),
                jdbc.queryForList("""
                        SELECT event_type FROM reservation_history
                        WHERE reservation_id = ? ORDER BY id
                        """, String.class, reservationId));
        assertEquals("History Guest", jdbc.queryForObject("""
                SELECT reservation_snapshot ->> 'guestName'
                FROM reservation_history
                WHERE reservation_id = ? AND event_type = 'CREATED'
                """, String.class, reservationId));
        assertEquals("Updated Guest", jdbc.queryForObject("""
                SELECT reservation_snapshot ->> 'guestName'
                FROM reservation_history
                WHERE reservation_id = ? AND event_type = 'UPDATED'
                """, String.class, reservationId));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentRequestsWithSameKeyCreateOneReservationAndOneHistoryEntry() throws Exception {
        String key = "reservation-concurrent-" + UUID.randomUUID();
        String body = """
                {"tableId":3,"date":"2035-06-22","time":"19:15","partySize":2,
                 "guestName":"Concurrent Guest","phone":"0201234567"}
                """;
        CountDownLatch start = new CountDownLatch(1);
        try {
            try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
                try {
                    Future<MvcResult> first = executor.submit(() -> {
                        start.await();
                        return mockMvc.perform(post("/api/reservations")
                                        .header("Idempotency-Key", key)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                                .andReturn();
                    });
                    Future<MvcResult> second = executor.submit(() -> {
                        start.await();
                        return mockMvc.perform(post("/api/reservations")
                                        .header("Idempotency-Key", key)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                                .andReturn();
                    });
                    start.countDown();

                    MvcResult firstResult = first.get(20, TimeUnit.SECONDS);
                    MvcResult secondResult = second.get(20, TimeUnit.SECONDS);
                    assertEquals(201, firstResult.getResponse().getStatus());
                    assertEquals(201, secondResult.getResponse().getStatus());
                    assertEquals(firstResult.getResponse().getContentAsString(),
                            secondResult.getResponse().getContentAsString());
                    assertEquals(firstResult.getResponse().getHeader("Location"),
                            secondResult.getResponse().getHeader("Location"));

                    Long reservationId = jdbc.queryForObject(
                            "SELECT reservation_id FROM idempotency_records WHERE idempotency_key = ?",
                            Long.class, key);
                    assertEquals(1, jdbc.queryForObject("""
                            SELECT COUNT(*) FROM reservations
                            WHERE id = ? AND cancelled_at IS NULL
                            """, Integer.class, reservationId));
                    assertEquals(1, jdbc.queryForObject("""
                            SELECT COUNT(*) FROM reservation_history
                            WHERE reservation_id = ? AND event_type = 'CREATED'
                            """, Integer.class, reservationId));
                } finally {
                    start.countDown();
                }
            }
        } finally {
            java.util.List<Long> ids = jdbc.queryForList(
                    "SELECT reservation_id FROM idempotency_records WHERE idempotency_key = ?",
                    Long.class, key);
            if (!ids.isEmpty()) {
                jdbc.update("DELETE FROM idempotency_records WHERE idempotency_key = ?", key);
                jdbc.update("DELETE FROM reservation_history WHERE reservation_id = ?", ids.get(0));
                jdbc.update("DELETE FROM reservations WHERE id = ?", ids.get(0));
            }
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void reservationWaitsForConcurrentTableRetirementAndThenReturnsNotFound() throws Exception {
        CountDownLatch tableLocked = new CountDownLatch(1);
        CountDownLatch releaseRetirement = new CountDownLatch(1);
        CountDownLatch requestStarted = new CountDownLatch(1);
        try {
            try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
                try {
                    Future<?> retirement = executor.submit(() -> {
                        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
                        transaction.executeWithoutResult(status -> {
                            assertTrue(tables.findActiveByIdForUpdate(4L).isPresent());
                            tableLocked.countDown();
                            try {
                                if (!releaseRetirement.await(10, TimeUnit.SECONDS)) {
                                    throw new IllegalStateException("Timed out waiting to retire the table");
                                }
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                                throw new IllegalStateException("Table retirement was interrupted", ex);
                            }
                            tables.deleteById(4L);
                        });
                    });
                    assertTrue(tableLocked.await(10, TimeUnit.SECONDS));

                    Future<MvcResult> reservation = executor.submit(() -> {
                        requestStarted.countDown();
                        return mockMvc.perform(post("/api/reservations")
                                        .header("Idempotency-Key", "retirement-race-" + UUID.randomUUID())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                {"tableId":4,"date":"2035-06-24","time":"19:15","partySize":2,
                                                 "guestName":"Retirement Race Guest","phone":"0201234567"}
                                                """))
                                .andReturn();
                    });
                    assertTrue(requestStarted.await(5, TimeUnit.SECONDS));
                    org.junit.jupiter.api.Assertions.assertThrows(TimeoutException.class,
                            () -> reservation.get(200, TimeUnit.MILLISECONDS));

                    releaseRetirement.countDown();
                    retirement.get(10, TimeUnit.SECONDS);
                    assertEquals(404, reservation.get(10, TimeUnit.SECONDS).getResponse().getStatus());
                } finally {
                    releaseRetirement.countDown();
                }
            }
        } finally {
            releaseRetirement.countDown();
            java.util.List<Long> ids = jdbc.queryForList("""
                    SELECT id FROM reservations
                    WHERE table_id = 4 AND reservation_date = DATE '2035-06-24'
                      AND reservation_time = TIME '19:15'
                    """, Long.class);
            for (Long id : ids) {
                jdbc.update("DELETE FROM reservation_history WHERE reservation_id = ?", id);
                jdbc.update("DELETE FROM reservations WHERE id = ?", id);
            }
            jdbc.update("UPDATE dining_tables SET retired_at = NULL WHERE id = 4");
        }
    }

    @Test
    void invalidDatesAndIdsReturnStructuredBadRequest() throws Exception {
        mockMvc.perform(get("/api/reservations").param("date", "not-a-date"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.date").exists());
        mockMvc.perform(get("/api/reservations/not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.id").exists());
        mockMvc.perform(delete("/api/reservations/not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.id").exists());
    }

    @Test
    void getsAReservation() throws Exception {
        mockMvc.perform(get("/api/reservations/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guestName").value("Ama Owusu"));
    }

    @Test
    void updatesAReservation() throws Exception {
        mockMvc.perform(put("/api/reservations/2").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.partySize").value(3));
    }

    @Test
    void deletesAReservation() throws Exception {
        mockMvc.perform(delete("/api/reservations/1")).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/reservations/1")).andExpect(status().isNotFound());
    }

    @Test
    void refusesAReservationForAnUnknownTable() throws Exception {
        mockMvc.perform(reservationPost(BODY.replace("\"tableId\":3", "\"tableId\":99")))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsAnInvalidReservation() throws Exception {
        mockMvc.perform(reservationPost("{\"tableId\":3,\"partySize\":0,\"guestName\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.date").exists())
                .andExpect(jsonPath("$.fields.partySize").exists());
    }

    @Test
    void rejectsAReservationWithAnOverlongPhoneNumber() throws Exception {
        String body = """
                {"tableId":3,"date":"2034-06-20","time":"19:15","partySize":2,
                 "guestName":"Guest","phone":"%s"}
                """.formatted("1".repeat(51));

        mockMvc.perform(reservationPost(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.phone").exists());
    }

    private MockHttpServletRequestBuilder reservationPost(String body) {
        return post("/api/reservations")
                .header("Idempotency-Key", "reservation-test-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }
}
