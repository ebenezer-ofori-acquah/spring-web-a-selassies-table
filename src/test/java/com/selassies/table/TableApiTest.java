package com.selassies.table;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// The current contract for tables. These tests must stay green.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TableApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    private static final String BODY = "{\"label\":\"T5\",\"seats\":8,\"area\":\"Private room\"}";

    @Test
    void listsTables() throws Exception {
        mockMvc.perform(get("/api/tables"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(greaterThanOrEqualTo(4)))
                .andExpect(jsonPath("$[0].label").value("T1"));
    }

    @Test
    void findsTablesThatFitAndAreFreeAtTheRequestedTime() throws Exception {
        mockMvc.perform(get("/api/availability")
                        .param("date", "2026-12-12")
                        .param("time", "19:00")
                        .param("partySize", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(1)))
                .andExpect(jsonPath("$[*].id", not(hasItem(2))));

        mockMvc.perform(get("/api/availability")
                        .param("date", "2026-12-12")
                        .param("time", "19:00")
                        .param("partySize", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(4)))
                .andExpect(jsonPath("$[*].id", not(hasItem(1))));
    }

    @Test
    void rejectsAnInvalidAvailabilityQuery() throws Exception {
        mockMvc.perform(get("/api/availability")
                        .param("date", "2026-12-12")
                        .param("time", "19:00")
                        .param("partySize", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.partySize").exists());
    }

    @Test
    void createsATable() throws Exception {
        mockMvc.perform(tablePost(BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location",
                        matchesPattern("http://localhost(?::\\d+)?/api/tables/\\d+")))
                .andExpect(jsonPath("$.seats").value(8));
    }

    @Test
    void replaysTheOriginalTableForTheSameKeyAndBody() throws Exception {
        String key = "table-retry-" + UUID.randomUUID();
        String label = "Retry-" + UUID.randomUUID();
        String body = "{\"label\":\"" + label + "\",\"seats\":2,\"area\":\"Testing\"}";

        MvcResult first = mockMvc.perform(post("/api/tables")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        MvcResult retry = mockMvc.perform(post("/api/tables")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();

        assertEquals(first.getResponse().getContentAsString(), retry.getResponse().getContentAsString());
        assertEquals(first.getResponse().getHeader("Location"), retry.getResponse().getHeader("Location"));
        assertTrue(first.getResponse().getHeader("Location").startsWith("http://localhost"));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM dining_tables WHERE label = ? AND retired_at IS NULL",
                Integer.class, label));

        mockMvc.perform(post("/api/tables")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("\"seats\":2", "\"seats\":3")))
                .andExpect(status().isConflict());
    }

    @Test
    void updatesATable() throws Exception {
        mockMvc.perform(put("/api/tables/1").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.label").value("T5"));
    }

    @Test
    void deletesATable() throws Exception {
        mockMvc.perform(delete("/api/tables/4")).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/tables/4")).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/reservations")
                        .header("Idempotency-Key", "retired-table-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"tableId":4,"date":"2035-06-23","time":"19:15","partySize":2,
                                 "guestName":"Retired Table Guest","phone":"0201234567"}
                                """))
                .andExpect(status().isNotFound());
    }

    @Test
    void preventsReducingCapacityBelowAnActiveReservation() throws Exception {
        mockMvc.perform(put("/api/tables/2").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label\":\"T2\",\"seats\":3,\"area\":\"Main floor\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(
                        "Table capacity cannot be reduced below an active reservation's party size"));

        mockMvc.perform(get("/api/tables/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seats").value(4));
    }

    @Test
    void rejectsAnInvalidTable() throws Exception {
        mockMvc.perform(tablePost("{\"label\":\"\",\"seats\":0,\"area\":\"Window\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.label").exists())
                .andExpect(jsonPath("$.fields.seats").exists());
    }

    @Test
    void rejectsATableLabelLongerThanTheDatabaseLimit() throws Exception {
        String body = "{\"label\":\"" + "x".repeat(101)
                + "\",\"seats\":2,\"area\":\"Testing\"}";

        mockMvc.perform(tablePost(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.label").exists());
    }

    @Test
    void requiresAnIdempotencyKeyToCreateATable() throws Exception {
        String label = "MissingKey-" + UUID.randomUUID();
        String body = "{\"label\":\"" + label + "\",\"seats\":2,\"area\":\"Testing\"}";

        mockMvc.perform(post("/api/tables").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['Idempotency-Key']").value("Required header is missing"));
        mockMvc.perform(post("/api/tables")
                        .header("Idempotency-Key", " ")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['Idempotency-Key']").exists());
        mockMvc.perform(post("/api/tables")
                        .header("Idempotency-Key", "x".repeat(256))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['Idempotency-Key']").exists());
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM dining_tables WHERE label = ? AND retired_at IS NULL",
                Integer.class, label));
    }

    @Test
    void openApiDocumentsStructuredClientErrorsForCrudRoutes() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/reservations'].get.responses['400']").exists())
                .andExpect(jsonPath("$.paths['/api/reservations/{id}'].get.responses['400']").exists())
                .andExpect(jsonPath("$.paths['/api/reservations/{id}'].delete.responses['400']").exists())
                .andExpect(jsonPath("$.paths['/api/tables/{id}'].get.responses['400']").exists())
                .andExpect(jsonPath("$.paths['/api/tables/{id}'].delete.responses['400']").exists())
                .andExpect(jsonPath("$.paths['/api/tables/{id}'].put.responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/reservations'].post.parameters[0].required").value(true))
                .andExpect(jsonPath("$.paths['/api/tables'].post.parameters[0].required").value(true));
    }

    private MockHttpServletRequestBuilder tablePost(String body) {
        return post("/api/tables")
                .header("Idempotency-Key", "table-test-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }
}
