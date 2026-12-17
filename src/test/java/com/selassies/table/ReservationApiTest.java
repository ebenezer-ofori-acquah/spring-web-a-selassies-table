package com.selassies.table;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// The current contract for reservations. These tests must stay green.
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class ReservationApiTest {

    @Autowired
    private MockMvc mockMvc;

    private static final String BODY = """
            {"tableId":3,"date":"2026-12-24","time":"19:30","partySize":3,
             "guestName":"Yaa Boateng","phone":"0209988776"}
            """;

    @Test
    void listsReservations() throws Exception {
        mockMvc.perform(get("/api/reservations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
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
                .andExpect(header().string("Location", endsWith("/api/reservations/3")))
                .andExpect(jsonPath("$.tableId").value(3))
                .andExpect(jsonPath("$.guestName").value("Yaa Boateng"));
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
}
