package com.selassies.table.controller;

import com.selassies.table.dto.TableRequest;
import com.selassies.table.dto.TableResponse;
import com.selassies.table.service.TableService;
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
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/tables")
public class TableController {

    private final TableService service;

    public TableController(TableService service) { this.service = service; }

    @GetMapping
    @Operation(summary = "List dining tables")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Dining tables returned",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = TableResponse.class))))
    })
    public List<TableResponse> list() { return service.list(); }

    @GetMapping("/{id}")
    @Operation(summary = "Get a dining table")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Dining table returned",
                    content = @Content(schema = @Schema(implementation = TableResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid table ID",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class))),
            @ApiResponse(responseCode = "404", description = "Table not found",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class)))
    })
    public TableResponse get(@PathVariable Long id) { return service.get(id); }

    @PostMapping
    @Operation(summary = "Create a dining table")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Table created or matching retry replayed",
                    headers = @Header(name = "Location", description = "URI of the created table",
                            schema = @Schema(type = "string")),
                    content = @Content(schema = @Schema(implementation = TableResponse.class))),
            @ApiResponse(responseCode = "400", description = "Missing or invalid Idempotency-Key or invalid request",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class))),
            @ApiResponse(responseCode = "409", description = "Idempotency key reused with a different request",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class)))
    })
    public ResponseEntity<TableResponse> create(
            @Parameter(name = "Idempotency-Key", in = ParameterIn.HEADER,
                    description = "Required. Reuse the same key and request body to replay a successful table creation",
                    required = true,
                    schema = @Schema(type = "string", maxLength = 255))
            @RequestHeader(value = "Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody TableRequest request) {
        TableService.TableCreation created = service.create(request, idempotencyKey);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.response().id()).toUri();
        return ResponseEntity.created(location).body(created.response());
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a dining table")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Dining table updated",
                    content = @Content(schema = @Schema(implementation = TableResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class))),
            @ApiResponse(responseCode = "404", description = "Table not found",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class))),
            @ApiResponse(responseCode = "409", description = "Capacity reduction conflicts with an active reservation",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class)))
    })
    public TableResponse update(@PathVariable Long id, @Valid @RequestBody TableRequest request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Retire a dining table")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Dining table retired"),
            @ApiResponse(responseCode = "400", description = "Invalid table ID",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class))),
            @ApiResponse(responseCode = "404", description = "Table not found",
                    content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ApiError.class)))
    })
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
