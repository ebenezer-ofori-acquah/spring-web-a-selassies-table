package com.selassies.table.model;

import java.time.LocalDate;
import java.time.LocalTime;

public record ReservationSnapshot(Long id, Long tableId, LocalDate date, LocalTime time,
                                  int partySize, String guestName, String phone) {
}
