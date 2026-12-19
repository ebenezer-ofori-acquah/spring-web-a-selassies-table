package com.selassies.table.controller;

import com.selassies.table.dto.AvailabilityRequest;
import com.selassies.table.dto.TableResponse;
import com.selassies.table.service.TableService;
import com.selassies.table.web.GlobalExceptionHandler;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/availability")
public class AvailabilityController {

    private final TableService service;

    public AvailabilityController(TableService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Find tables available for a reservation")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Available tables returned",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = TableResponse.class)))),
            @ApiResponse(responseCode = "400", description = "Invalid query parameters",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class)))
    })
    public List<TableResponse> findAvailable(@Valid @ModelAttribute @ParameterObject AvailabilityRequest request) {
        return service.available(request.date(), request.time(), request.partySize());
    }
}
