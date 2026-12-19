package com.selassies.table.service;

import com.selassies.table.dto.TableRequest;
import com.selassies.table.dto.TableResponse;
import com.selassies.table.exception.ConflictException;
import com.selassies.table.exception.NotFoundException;
import com.selassies.table.model.DiningTable;
import com.selassies.table.model.TableSnapshot;
import com.selassies.table.repository.DiningTableRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@Service
public class TableService {

    private final DiningTableRepository tables;
    private final IdempotencyService idempotency;

    public TableService(DiningTableRepository tables, IdempotencyService idempotency) {
        this.tables = tables;
        this.idempotency = idempotency;
    }

    public List<TableResponse> list() { return tables.findAll().stream().map(TableService::toResponse).toList(); }

    public List<TableResponse> available(LocalDate date, LocalTime time, int partySize) {
        if (partySize > tables.maximumActiveCapacity()) {
            return List.of();
        }
        return tables.findAvailable(date, time, partySize).stream().map(TableService::toResponse).toList();
    }

    public TableResponse get(Long id) { return toResponse(find(id)); }

    @Transactional
    public TableResponse create(TableRequest request, String idempotencyKey) {
        String fingerprint = IdempotencySupport.fingerprint(request);
        var previous = idempotency.replay(idempotencyKey, fingerprint, tables);
        if (previous.isPresent()) {
            return toResponse(previous.get());
        }

        TableResponse response = toResponse(
                tables.save(new DiningTable(null, request.label(), request.seats(), request.area())));
        idempotency.save(idempotencyKey, fingerprint,
                new TableSnapshot(response.id(), response.label(),
                        response.seats(), response.area()),
                tables);
        return response;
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

    private static TableResponse toResponse(TableSnapshot snapshot) {
        return new TableResponse(snapshot.id(), snapshot.label(), snapshot.seats(), snapshot.area());
    }

}
