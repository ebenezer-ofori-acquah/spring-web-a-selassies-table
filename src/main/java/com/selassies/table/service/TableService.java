package com.selassies.table.service;

import com.selassies.table.dto.TableRequest;
import com.selassies.table.dto.TableResponse;
import com.selassies.table.exception.NotFoundException;
import com.selassies.table.model.DiningTable;
import com.selassies.table.repository.DiningTableRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class TableService {

    private final DiningTableRepository tables;

    public TableService(DiningTableRepository tables) { this.tables = tables; }

    public List<TableResponse> list() { return tables.findAll().stream().map(TableService::toResponse).toList(); }

    public TableResponse get(Long id) { return toResponse(find(id)); }

    public TableResponse create(TableRequest request) {
        return toResponse(tables.save(new DiningTable(null, request.label(), request.seats(), request.area())));
    }

    public TableResponse update(Long id, TableRequest request) {
        find(id);
        return toResponse(tables.save(new DiningTable(id, request.label(), request.seats(), request.area())));
    }

    public void delete(Long id) {
        find(id);
        tables.deleteById(id);
    }

    private DiningTable find(Long id) {
        return tables.findById(id).orElseThrow(() -> new NotFoundException("Table " + id + " not found"));
    }

    static TableResponse toResponse(DiningTable t) {
        return new TableResponse(t.getId(), t.getLabel(), t.getSeats(), t.getArea());
    }
}
