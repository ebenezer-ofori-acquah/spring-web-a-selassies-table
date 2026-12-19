package com.selassies.table.controller;

import com.selassies.table.dto.ReservationRequest;
import com.selassies.table.dto.ReservationResponse;
import com.selassies.table.service.ReservationService;
import com.selassies.table.web.GlobalExceptionHandler;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/reservations")
public class ReservationController {

    private final ReservationService service;

    public ReservationController(ReservationService service) { this.service = service; }

    @GetMapping
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Reservations returned",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = ReservationResponse.class)))),
            @ApiResponse(responseCode = "400", description = "Invalid date",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class)))
    })
    public List<ReservationResponse> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.list(date);
    }

    @GetMapping("/{id}")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Reservation returned",
                    content = @Content(schema = @Schema(implementation = ReservationResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid reservation ID",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class))),
            @ApiResponse(responseCode = "404", description = "Reservation not found",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class)))
    })
    public ReservationResponse get(@PathVariable Long id) { return service.get(id); }

    @PostMapping
    @Operation(summary = "Create a reservation")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Reservation created or matching retry replayed",
                    headers = @Header(name = "Location", description = "URI of the created reservation",
                            schema = @Schema(type = "string")),
                    content = @Content(schema = @Schema(implementation = ReservationResponse.class))),
            @ApiResponse(responseCode = "400", description = "Missing or invalid Idempotency-Key or invalid request",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class))),
            @ApiResponse(responseCode = "404", description = "Table not found",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class))),
            @ApiResponse(responseCode = "409", description = "Table slot, capacity, or idempotency key conflict",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class)))
    })
    public ResponseEntity<ReservationResponse> create(
            @Parameter(name = "Idempotency-Key", in = ParameterIn.HEADER,
                    description = "Required. Reuse the same key and request body to replay a successful booking",
                    required = true,
                    schema = @Schema(type = "string", maxLength = 255))
            @RequestHeader(value = "Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody ReservationRequest request) {
        ReservationService.ReservationCreation created = service.create(request, idempotencyKey);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.response().id()).toUri();
        return ResponseEntity.created(location).body(created.response());
    }

    @PutMapping("/{id}")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Reservation updated",
                    content = @Content(schema = @Schema(implementation = ReservationResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class))),
            @ApiResponse(responseCode = "404", description = "Reservation or table not found",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class))),
            @ApiResponse(responseCode = "409", description = "Table slot or capacity conflict",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class)))
    })
    public ReservationResponse update(@PathVariable Long id, @Valid @RequestBody ReservationRequest request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Reservation cancelled"),
            @ApiResponse(responseCode = "400", description = "Invalid reservation ID",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class))),
            @ApiResponse(responseCode = "404", description = "Reservation not found",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class)))
    })
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
