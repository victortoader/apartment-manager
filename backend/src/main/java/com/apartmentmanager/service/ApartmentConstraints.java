package com.apartmentmanager.service;

import com.apartmentmanager.model.ApartmentStatus;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

/**
 * What a person may send for an apartment and its documents.
 * Every method throws {@link InvalidInputException} (answered with 400) for anything else.
 */
public final class ApartmentConstraints {

    /** File types accepted as apartment documents. */
    public static final Set<String> DOCUMENT_EXTENSIONS = Set.of("pdf", "doc", "docx", "jpg", "jpeg", "png");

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
        if (!(value instanceof String name) || Arrays.stream(ApartmentStatus.values()).noneMatch(s -> s.name().equals(name))) {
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

    /** Numbers may be left out (null); otherwise they must not be negative. */
    public static void checkNumbers(Double price, Integer rooms, Double area) {
        checkNotNegative("price", price);
        checkNotNegative("rooms", rooms);
        checkNotNegative("area", area);
    }

    private static void checkNotNegative(String field, Number value) {
        if (value != null && (!Double.isFinite(value.doubleValue()) || value.doubleValue() < 0)) {
            throw new InvalidInputException(field + " must be at least 0");
        }
    }

    /** AVAILABLE_FROM needs the date it applies from. */
    public static void checkDate(ApartmentStatus status, LocalDate availableFrom) {
        if (status == ApartmentStatus.AVAILABLE_FROM && availableFrom == null) {
            throw new InvalidInputException("This status needs the date it applies from");
        }
    }

    public static void checkDocumentName(String fileName) {
        int dot = fileName == null ? -1 : fileName.lastIndexOf('.');
        String extension = dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!DOCUMENT_EXTENSIONS.contains(extension)) {
            throw new InvalidInputException("File type must be one of pdf, doc, docx, jpg, jpeg, png");
        }
    }
}
