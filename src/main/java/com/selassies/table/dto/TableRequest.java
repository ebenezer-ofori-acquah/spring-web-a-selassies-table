package com.selassies.table.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record TableRequest(@NotBlank String label, @Min(1) int seats, @NotBlank String area) {
}
