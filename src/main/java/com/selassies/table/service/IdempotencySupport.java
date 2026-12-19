package com.selassies.table.service;

import com.selassies.table.exception.InvalidRequestException;
import com.selassies.table.dto.ReservationRequest;
import com.selassies.table.dto.TableRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

final class IdempotencySupport {

    private static final Logger LOGGER = LoggerFactory.getLogger(IdempotencySupport.class);

    private IdempotencySupport() {
    }

    static void validateKey(String key) {
        if (key == null || key.isBlank() || key.length() > 255) {
            throw new InvalidRequestException("Invalid Idempotency-Key",
                    Map.of("Idempotency-Key", "Must contain 1 to 255 characters"));
        }
    }

    static String fingerprint(ReservationRequest request) {
        return fingerprint(
                request.tableId() == null ? null : request.tableId().toString(),
                request.date() == null ? null : request.date().toString(),
                request.time() == null ? null : request.time().toString(),
                Integer.toString(request.partySize()),
                request.guestName(),
                request.phone());
    }

    static String fingerprint(TableRequest request) {
        return fingerprint(
                request.label(),
                Integer.toString(request.seats()),
                request.area());
    }

    private static String fingerprint(String... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String value : values) {
                if (value == null) {
                    digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(-1).array());
                    continue;
                }
                byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            LOGGER.error("SHA-256 is unavailable; idempotency request fingerprinting failed", ex);
            throw new IllegalStateException("Could not fingerprint request", ex);
        }
    }
}
