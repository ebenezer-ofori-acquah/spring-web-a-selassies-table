package com.selassies.table.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record TableRequest(
        @NotBlank @Size(max = 100) String label,
        @Positive int seats,
        @NotBlank @Size(max = 100) String area) {
}
