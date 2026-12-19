package com.selassies.table.service;

import com.selassies.table.exception.ConflictException;
import com.selassies.table.repository.IdempotencyStore;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class IdempotencyService {

    public <T> Optional<T> replay(String key, String fingerprint, IdempotencyStore<T> store) {
        IdempotencySupport.validateKey(key);
        store.lockIdempotencyKey(key);
        return store.findIdempotencyRecord(key).map(record -> {
            if (!record.requestFingerprint().equals(fingerprint)) {
                throw new ConflictException("Idempotency-Key was already used with a different request");
            }
            return record.snapshot();
        });
    }

    public <T> void save(String key, String fingerprint, T snapshot, IdempotencyStore<T> store) {
        store.saveIdempotencyRecord(key, fingerprint, snapshot);
    }
}
