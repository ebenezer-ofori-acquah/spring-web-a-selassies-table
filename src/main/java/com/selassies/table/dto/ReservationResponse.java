package com.selassies.table.dto;

import java.time.LocalDate;
import java.time.LocalTime;

public record ReservationResponse(Long id, Long tableId, LocalDate date, LocalTime time,
                                  int partySize, String guestName, String phone) {
}
