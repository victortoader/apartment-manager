package com.apartmentmanager.knowledge;

/** Checks against the constraints of knowledge/ontology/shapes.ttl that several callers share. */
public final class Constraints {

    private Constraints() {}

    /** True when the ontology requires the field and the value is absent or blank. */
    public static boolean missing(String field, String value) {
        return Vocabulary.get().isRequired(field) && (value == null || value.isBlank());
    }
}
