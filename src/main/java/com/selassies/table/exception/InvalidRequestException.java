package com.selassies.table.exception;

import java.util.Map;

public class InvalidRequestException extends RuntimeException {
    private final Map<String, String> fields;

    public InvalidRequestException(String message, Map<String, String> fields) {
        super(message);
        this.fields = Map.copyOf(fields);
    }

    public Map<String, String> getFields() {
        return fields;
    }
}
