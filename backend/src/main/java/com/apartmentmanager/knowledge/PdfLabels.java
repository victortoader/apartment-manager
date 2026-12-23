package com.apartmentmanager.knowledge;

import java.util.Map;

/**
 * The words printed in a protocol PDF: those the request sends (the UI language's), else the German ones.
 * Both the set of keys and the German words come from the ontology (knowledge/ontology/protocol.ttl).
 */
public class PdfLabels {

    public static final String[] STATUS_COLUMNS = {"new", "normal", "defect", "missing"};

    private final Map<String, String> labels;

    public PdfLabels(Map<String, String> labels) {
        this.labels = labels == null ? Map.of() : labels;
    }

    public String get(String key) {
        String value = labels.get(key);
        if (value != null && !value.isBlank()) {
            return value;
        }
        return Vocabulary.get().germanPdfLabels().getOrDefault(key, key);
    }

    public static boolean isValidLabelKey(String key) {
        return Vocabulary.get().germanPdfLabels().containsKey(key);
    }
}
