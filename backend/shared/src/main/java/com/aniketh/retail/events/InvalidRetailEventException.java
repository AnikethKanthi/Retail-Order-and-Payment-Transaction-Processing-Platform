package com.aniketh.retail.events;

public class InvalidRetailEventException extends RuntimeException {
    public InvalidRetailEventException(String message) {
        super(message);
    }
}
