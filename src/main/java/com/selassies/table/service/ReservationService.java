package com.selassies.table.service;

import com.selassies.table.dto.ReservationRequest;
import com.selassies.table.dto.ReservationResponse;
import com.selassies.table.exception.ConflictException;
import com.selassies.table.exception.NotFoundException;
import com.selassies.table.model.DiningTable;
import com.selassies.table.model.Reservation;
import com.selassies.table.repository.DiningTableRepository;
import com.selassies.table.repository.ReservationRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
public class ReservationService {

    private final ReservationRepository reservations;
    private final DiningTableRepository tables;

    public ReservationService(ReservationRepository reservations, DiningTableRepository tables) {
        this.reservations = reservations;
        this.tables = tables;
    }

    public List<ReservationResponse> list(LocalDate date) {
        List<Reservation> found = date == null ? reservations.findAll() : reservations.findByDate(date);
        return found.stream().map(ReservationService::toResponse).toList();
    }

    public ReservationResponse get(Long id) { return toResponse(find(id)); }

    @Transactional
    public ReservationCreation create(ReservationRequest request, String idempotencyKey) {
        IdempotencySupport.validateKey(idempotencyKey);
        reservations.lockIdempotencyKey(idempotencyKey);
        var previous = reservations.findIdempotencyRecord(idempotencyKey);
        if (previous.isPresent()) {
            String fingerprint = IdempotencySupport.fingerprint(request);
            if (!previous.get().requestFingerprint().equals(fingerprint)) {
                throw new ConflictException("Idempotency-Key was already used with a different request");
            }
            return new ReservationCreation(previous.get().response());
        }

        requireTableCapacity(request);
        try {
            Reservation saved = reservations.save(new Reservation(null, request.tableId(), request.date(),
                    request.time(), request.partySize(), request.guestName(), request.phone()));
            ReservationResponse response = toResponse(saved);
            String location = "/api/reservations/" + response.id();
            reservations.saveIdempotencyRecord(idempotencyKey,
                    IdempotencySupport.fingerprint(request), response,
                    location);
            return new ReservationCreation(response);
        } catch (DuplicateKeyException ex) {
            throw new ConflictException("The selected table is already reserved for that date and time");
        }
    }

    @Transactional
    public ReservationResponse update(Long id, ReservationRequest request) {
        find(id);
        requireTableCapacity(request);
        try {
            Reservation saved = reservations.save(new Reservation(id, request.tableId(), request.date(),
                    request.time(), request.partySize(), request.guestName(), request.phone()));
            return toResponse(saved);
        } catch (DuplicateKeyException ex) {
            throw new ConflictException("The selected table is already reserved for that date and time");
        }
    }

    @Transactional
    public void delete(Long id) {
        find(id);
        reservations.deleteById(id);
    }

    private Reservation find(Long id) {
        return reservations.findById(id).orElseThrow(() -> new NotFoundException("Reservation " + id + " not found"));
    }

    private void requireTableCapacity(ReservationRequest request) {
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

    public record ReservationCreation(ReservationResponse response) {
    }
}
