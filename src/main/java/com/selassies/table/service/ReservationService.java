package com.selassies.table.service;

import com.selassies.table.dto.ReservationRequest;
import com.selassies.table.dto.ReservationResponse;
import com.selassies.table.exception.ConflictException;
import com.selassies.table.exception.NotFoundException;
import com.selassies.table.model.DiningTable;
import com.selassies.table.model.Reservation;
import com.selassies.table.model.ReservationSnapshot;
import com.selassies.table.repository.DiningTableRepository;
import com.selassies.table.repository.ReservationRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
public class ReservationService {

    private final ReservationRepository reservations;
    private final DiningTableRepository tables;
    private final IdempotencyService idempotency;

    public ReservationService(ReservationRepository reservations, DiningTableRepository tables,
                              IdempotencyService idempotency) {
        this.reservations = reservations;
        this.tables = tables;
        this.idempotency = idempotency;
    }

    public List<ReservationResponse> list(LocalDate date) {
        List<Reservation> found = date == null ? reservations.findAll() : reservations.findByDate(date);
        return found.stream().map(ReservationService::toResponse).toList();
    }

    public ReservationResponse get(Long id) { return toResponse(find(id)); }

    @Transactional
    public ReservationResponse create(ReservationRequest request, String idempotencyKey) {
        String fingerprint = IdempotencySupport.fingerprint(request);
        var previous = idempotency.replay(idempotencyKey, fingerprint, reservations);
        if (previous.isPresent()) {
            return toResponse(previous.get());
        }

        loadTableAndCheckCapacity(request);
        Reservation saved;
        try {
            saved = reservations.save(new Reservation(null, request.tableId(), request.date(),
                    request.time(), request.partySize(), request.guestName(), request.phone()));
        } catch (DuplicateKeyException ex) {
            throw new ConflictException("The selected table is already reserved for that date and time", ex);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("The reservation conflicts with the current table state", ex);
        }
        ReservationResponse response = toResponse(saved);
        idempotency.save(idempotencyKey, fingerprint, snapshot(response), reservations);
        return response;
    }

    @Transactional
    public ReservationResponse update(Long id, ReservationRequest request) {
        find(id);
        loadTableAndCheckCapacity(request);
        try {
            Reservation saved = reservations.save(new Reservation(id, request.tableId(), request.date(),
                    request.time(), request.partySize(), request.guestName(), request.phone()));
            return toResponse(saved);
        } catch (DuplicateKeyException ex) {
            throw new ConflictException("The selected table is already reserved for that date and time", ex);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("The reservation conflicts with the current table state", ex);
        }
    }

    @Transactional
    public void delete(Long id) {
        if (!reservations.cancelById(id)) {
            throw new NotFoundException("Reservation " + id + " not found");
        }
    }

    private Reservation find(Long id) {
        return reservations.findById(id).orElseThrow(() -> new NotFoundException("Reservation " + id + " not found"));
    }

    private void loadTableAndCheckCapacity(ReservationRequest request) {
        DiningTable table = tables.findActiveByIdForUpdate(request.tableId())
                .orElseThrow(() -> new NotFoundException("Table " + request.tableId() + " not found"));
        if (request.partySize() > table.getSeats()) {
            throw new ConflictException("Party size exceeds the selected table's capacity");
        }
    }

    static ReservationResponse toResponse(Reservation r) {
        return new ReservationResponse(r.getId(), r.getTableId(), r.getDate(), r.getTime(),
                r.getPartySize(), r.getGuestName(), r.getPhone());
    }

    private static ReservationResponse toResponse(ReservationSnapshot snapshot) {
        return new ReservationResponse(snapshot.id(), snapshot.tableId(), snapshot.date(), snapshot.time(),
                snapshot.partySize(), snapshot.guestName(), snapshot.phone());
    }

    private static ReservationSnapshot snapshot(ReservationResponse response) {
        return new ReservationSnapshot(response.id(), response.tableId(), response.date(),
                response.time(), response.partySize(), response.guestName(), response.phone());
    }
}
