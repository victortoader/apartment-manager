package com.apartmentmanager.knowledge;

/** A request sent something the ontology's constraints do not allow. Answered with 400 and the message. */
public class InvalidInputException extends RuntimeException {

    public InvalidInputException(String message) {
        super(message);
    }
}
