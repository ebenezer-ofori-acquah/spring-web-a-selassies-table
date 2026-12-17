package com.selassies.table.repository;

import com.selassies.table.model.DiningTable;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Repository
public class DiningTableRepository {

    private final Map<Long, DiningTable> store = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();

    public DiningTableRepository() {
        save(new DiningTable(null, "T1", 2, "Window"));
        save(new DiningTable(null, "T2", 4, "Main floor"));
        save(new DiningTable(null, "T3", 4, "Main floor"));
        save(new DiningTable(null, "T4", 6, "Terrace"));
    }

    public List<DiningTable> findAll() {
        return store.values().stream().sorted(Comparator.comparing(DiningTable::getId)).toList();
    }

    public Optional<DiningTable> findById(Long id) { return Optional.ofNullable(store.get(id)); }

    public boolean existsById(Long id) { return store.containsKey(id); }

    public DiningTable save(DiningTable table) {
        Long id = table.getId() != null ? table.getId() : sequence.incrementAndGet();
        DiningTable saved = new DiningTable(id, table.getLabel(), table.getSeats(), table.getArea());
        store.put(id, saved);
        return saved;
    }

    public void deleteById(Long id) { store.remove(id); }
}
