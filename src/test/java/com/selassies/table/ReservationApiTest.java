package com.selassies.table;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
        mockMvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content(BODY))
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
        mockMvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(BODY.replace("\"tableId\":3", "\"tableId\":99")))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsAnInvalidReservation() throws Exception {
        mockMvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tableId\":3,\"partySize\":0,\"guestName\":\"\"}"))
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

        mockMvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.phone").exists());
    }
}
