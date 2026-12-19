package com.selassies.table.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalTime;

public record ReservationRequest(
        @NotNull @Positive Long tableId,
        @NotNull LocalDate date,
        @NotNull LocalTime time,
        @Positive int partySize,
        @NotBlank @Size(max = 200) String guestName,
        @NotBlank @Size(max = 50)
        @Pattern(regexp = "\\+?[0-9][0-9 ()-]{6,24}",
                message = "Must contain a phone number using digits and optional spaces, parentheses, or hyphens")
        String phone) {
}
