package com.apartmentmanager.knowledge;

import com.apartmentmanager.model.ApartmentStatus;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * What a person may send for an apartment and its documents, as stated in knowledge/ontology/shapes.ttl.
 * Every method throws {@link InvalidInputException} (answered with 400) for anything else.
 */
public final class ApartmentConstraints {

    private ApartmentConstraints() {}

    public static Double price(Object value) {
        if (value == null) return null;
        try {
            return Double.parseDouble(value.toString());
        } catch (NumberFormatException e) {
            throw new InvalidInputException("price must be a number");
        }
    }

    public static ApartmentStatus status(Object value) {
        if (!(value instanceof String name) || !Vocabulary.get().allowed("apartmentStatus").contains(name)) {
            throw new InvalidInputException("Unknown apartment status");
        }
        return ApartmentStatus.valueOf(name);
    }

    public static LocalDate date(Object value) {
        if (value == null || value.toString().isEmpty()) return null;
        try {
            return LocalDate.parse(value.toString());
        } catch (DateTimeParseException e) {
            throw new InvalidInputException("availableFrom must be a date (yyyy-mm-dd)");
        }
    }

    /** Numbers may be left out (null). */
    public static void checkNumbers(Double price, Integer rooms, Double area) {
        checkMinimum("price", price);
        checkMinimum("rooms", rooms);
        checkMinimum("area", area);
    }

    private static void checkMinimum(String field, Number value) {
        double minimum = Vocabulary.get().minimum(field);
        if (value != null && (!Double.isFinite(value.doubleValue()) || value.doubleValue() < minimum)) {
            throw new InvalidInputException(field + " must be at least " + minimum);
        }
    }

    public static void checkDate(ApartmentStatus status, LocalDate availableFrom) {
        if (status != null && availableFrom == null && Vocabulary.get().statusesRequiringDate().contains(status.name())) {
            throw new InvalidInputException("This status needs the date it applies from");
        }
    }

    public static void checkDocumentName(String fileName) {
        int dot = fileName == null ? -1 : fileName.lastIndexOf('.');
        String extension = dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!Vocabulary.get().allowed("documentExtension").contains(extension)) {
            throw new InvalidInputException("File type must be one of " + String.join(", ", Vocabulary.get().allowed("documentExtension")));
        }
    }
}
