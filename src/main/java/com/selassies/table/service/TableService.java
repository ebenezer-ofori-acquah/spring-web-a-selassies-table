package com.selassies.table.service;

import com.selassies.table.dto.TableRequest;
import com.selassies.table.dto.TableResponse;
import com.selassies.table.exception.ConflictException;
import com.selassies.table.exception.NotFoundException;
import com.selassies.table.model.DiningTable;
import com.selassies.table.repository.DiningTableRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@Service
public class TableService {

    private final DiningTableRepository tables;

    public TableService(DiningTableRepository tables) {
        this.tables = tables;
    }

    public List<TableResponse> list() { return tables.findAll().stream().map(TableService::toResponse).toList(); }

    public List<TableResponse> available(LocalDate date, LocalTime time, int partySize) {
        return tables.findAvailable(date, time, partySize).stream().map(TableService::toResponse).toList();
    }

    public TableResponse get(Long id) { return toResponse(find(id)); }

    @Transactional
    public TableCreation create(TableRequest request, String idempotencyKey) {
        IdempotencySupport.validateKey(idempotencyKey);
        tables.lockIdempotencyKey(idempotencyKey);
        var previous = tables.findIdempotencyRecord(idempotencyKey);
        if (previous.isPresent()) {
            String fingerprint = IdempotencySupport.fingerprint(request);
            if (!previous.get().requestFingerprint().equals(fingerprint)) {
                throw new ConflictException("Idempotency-Key was already used with a different request");
            }
            return new TableCreation(previous.get().response());
        }

        TableResponse response = toResponse(
                tables.save(new DiningTable(null, request.label(), request.seats(), request.area())));
        tables.saveIdempotencyRecord(idempotencyKey,
                IdempotencySupport.fingerprint(request), response,
                "/api/tables/" + response.id());
        return new TableCreation(response);
    }

    @Transactional
    public TableResponse update(Long id, TableRequest request) {
        findActiveForUpdate(id);
        if (tables.hasActiveReservationExceedingCapacity(id, request.seats())) {
            throw new ConflictException("Table capacity cannot be reduced below an active reservation's party size");
        }
        return toResponse(tables.save(new DiningTable(id, request.label(), request.seats(), request.area())));
    }

    @Transactional
    public void delete(Long id) {
        findActiveForUpdate(id);
        tables.deleteById(id);
    }

    private DiningTable find(Long id) {
        return tables.findById(id).orElseThrow(() -> new NotFoundException("Table " + id + " not found"));
    }

    private DiningTable findActiveForUpdate(Long id) {
        return tables.findActiveByIdForUpdate(id)
                .orElseThrow(() -> new NotFoundException("Table " + id + " not found"));
    }

    static TableResponse toResponse(DiningTable t) {
        return new TableResponse(t.getId(), t.getLabel(), t.getSeats(), t.getArea());
    }

    public record TableCreation(TableResponse response) {
    }
}
