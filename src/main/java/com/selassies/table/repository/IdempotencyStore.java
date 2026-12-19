package com.selassies.table.repository;

import java.util.Optional;

public interface IdempotencyStore<T> {
    void lockIdempotencyKey(String key);

    Optional<StoredResult<T>> findIdempotencyRecord(String key);

    void saveIdempotencyRecord(String key, String fingerprint, T snapshot);

    record StoredResult<T>(String requestFingerprint, T snapshot) {
    }
}
