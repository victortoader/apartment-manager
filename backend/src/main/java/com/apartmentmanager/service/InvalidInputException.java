package com.apartmentmanager.service;

/** A request sent a value that is not allowed. Answered with 400 and the message (see GlobalExceptionHandler). */
public class InvalidInputException extends RuntimeException {

    public InvalidInputException(String message) {
        super(message);
    }
}
