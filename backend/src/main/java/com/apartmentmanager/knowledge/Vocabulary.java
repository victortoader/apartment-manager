package com.apartmentmanager.knowledge;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The vocabulary of the app's domain, with its rules and constraints.
 *
 * <p>It is read from {@code vocabulary.json}, which is generated from the ontology in {@code knowledge/ontology/}
 * by {@code knowledge/generator}. Do not copy these values into code: change the ontology and run
 * {@code npm run generate} in {@code knowledge/}. The frontend reads the same file.
 *
 * <p>A plain class with a static accessor (not a Spring bean) because the callers are static code such as
 * {@code BillExtractionService.parse} and {@code PROMPT}.
 */
public final class Vocabulary {

    public record DocumentType(String key, Map<String, String> labels, String definition, List<String> keywords) {}

    /** {@code apiValue} is the string stored in the database; {@code key} is what code and prompt use. */
    public record BillType(String key, String apiValue, boolean fallback, Map<String, String> labels,
                           String definition, List<String> hints) {}

    public record Currency(String code, boolean isDefault, List<String> aliases, Integer promptExampleOrder) {}

    /** The numbers of knowledge/ontology/rules.ttl that the backend obeys. */
    public record Rules(double typeConfirmedFrom, double confidenceWhenMissing, double confidenceCapWithoutAmount) {}

    private static final class Holder {
        static final Vocabulary INSTANCE = load();
    }

    public static Vocabulary get() {
        return Holder.INSTANCE;
    }

    private final List<DocumentType> documentTypes;
    private final List<BillType> billTypes;
    private final List<Currency> currencies;
    private final Rules rules;
    private final double minAmount;
    private Set<String> rowStatuses;
    private Map<String, String> germanPdfLabels;
    private int pdfLabelMaxLength;
    private final Map<String, Set<String>> allowed = new LinkedHashMap<>();
    private final Map<String, Double> minimums = new LinkedHashMap<>();
    private Set<String> statusesRequiringDate;
    private final Set<String> required = new LinkedHashSet<>();
    private int ticketPhotoLimit;
    private final Map<String, String> patterns = new LinkedHashMap<>();
    private final Set<String> rolesWithApartment = new LinkedHashSet<>();

    private Vocabulary(List<DocumentType> documentTypes, List<BillType> billTypes, List<Currency> currencies,
                       Rules rules, double minAmount) {
        this.rules = rules;
        this.minAmount = minAmount;
        this.documentTypes = List.copyOf(documentTypes);
        this.billTypes = List.copyOf(billTypes);
        this.currencies = List.copyOf(currencies);
    }

    private static Vocabulary load() {
        try (InputStream in = Vocabulary.class.getResourceAsStream("/vocabulary.json")) {
            if (in == null) throw new IllegalStateException("vocabulary.json is missing from the classpath; run `npm run generate` in knowledge/");
            JsonNode root = new ObjectMapper().readTree(in);

            List<DocumentType> documentTypes = new ArrayList<>();
            for (JsonNode node : root.get("documentTypes")) {
                documentTypes.add(new DocumentType(node.get("key").asString(), labels(node.get("labels")),
                        node.get("definition").asString(), strings(node.get("keywords"))));
            }
            List<BillType> billTypes = new ArrayList<>();
            for (JsonNode node : root.get("billTypes")) {
                billTypes.add(new BillType(node.get("key").asString(), node.get("apiValue").asString(),
                        node.get("fallback").asBoolean(), labels(node.get("labels")),
                        node.get("definition").asString(), strings(node.get("hints"))));
            }
            List<Currency> currencies = new ArrayList<>();
            for (JsonNode node : root.get("currencies")) {
                JsonNode example = node.get("promptExampleOrder");
                currencies.add(new Currency(node.get("code").asString(), node.get("isDefault").asBoolean(),
                        strings(node.get("aliases")), example == null || example.isNull() ? null : example.asInt()));
            }
            JsonNode rules = root.get("rules");
            Vocabulary vocabulary = new Vocabulary(documentTypes, billTypes, currencies,
                    new Rules(number(rules, "typeConfirmedFrom"), number(rules, "confidenceWhenMissing"),
                            number(rules, "confidenceCapWithoutAmount")),
                    number(root.get("constraints").get("amount"), "min"));
            vocabulary.rowStatuses = Set.copyOf(strings(root.get("constraints").get("rowStatus").get("allowed")));
            Map<String, String> german = new LinkedHashMap<>();
            root.get("pdfLabels").properties().forEach(entry -> german.put(entry.getKey(), entry.getValue().get("de").asString()));
            vocabulary.germanPdfLabels = Map.copyOf(german);
            vocabulary.pdfLabelMaxLength = (int) number(rules, "pdfLabelMaxLength");
            root.get("constraints").properties().forEach(entry -> {
                JsonNode constraint = entry.getValue();
                if (constraint.has("allowed")) vocabulary.allowed.put(entry.getKey(), new LinkedHashSet<>(strings(constraint.get("allowed"))));
                if (constraint.has("min")) vocabulary.minimums.put(entry.getKey(), constraint.get("min").asDouble());
            });
            root.get("constraints").properties().forEach(entry -> {
                if (entry.getValue().has("required")) vocabulary.required.add(entry.getKey());
            });
            vocabulary.ticketPhotoLimit = (int) number(rules, "ticketPhotoLimit");
            for (JsonNode node : root.get("roles")) {
                if (node.get("mayHaveApartment").asBoolean()) vocabulary.rolesWithApartment.add(node.get("key").asString());
            }
            root.get("constraints").properties().forEach(entry -> {
                if (entry.getValue().has("pattern")) vocabulary.patterns.put(entry.getKey(), entry.getValue().get("pattern").asString());
            });
            Set<String> needDate = new LinkedHashSet<>();
            for (JsonNode node : root.get("apartmentStatuses")) {
                if (node.get("requiresDate").asBoolean()) needDate.add(node.get("key").asString());
            }
            vocabulary.statusesRequiringDate = Set.copyOf(needDate);
            return vocabulary;
        } catch (IOException e) {
            throw new IllegalStateException("Could not read vocabulary.json", e);
        }
    }

    private static double number(JsonNode object, String field) {
        JsonNode value = object.get(field);
        if (value == null || !value.isNumber()) throw new IllegalStateException("vocabulary.json has no number " + field);
        return value.asDouble();
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        for (JsonNode item : array) values.add(item.asString());
        return values;
    }

    private static Map<String, String> labels(JsonNode object) {
        Map<String, String> labels = new LinkedHashMap<>();
        object.properties().forEach(entry -> labels.put(entry.getKey(), entry.getValue().asString()));
        return labels;
    }

    public List<DocumentType> documentTypes() { return documentTypes; }

    public List<BillType> billTypes() { return billTypes; }

    public List<Currency> currencies() { return currencies; }

    public Rules rules() { return rules; }

    /** The values a constrained field may have (knowledge/ontology/shapes.ttl). */
    public Set<String> allowed(String field) {
        Set<String> values = allowed.get(field);
        if (values == null) throw new IllegalStateException("No allowed values for " + field);
        return values;
    }

    /** The smallest value a constrained number may have. */
    public double minimum(String field) {
        Double value = minimums.get(field);
        if (value == null) throw new IllegalStateException("No minimum for " + field);
        return value;
    }

    /** Whether a field must be there and not blank. */
    public boolean isRequired(String field) { return required.contains(field); }

    /** Whether a user with this role can be given an assigned apartment. */
    public boolean mayHaveApartment(String role) { return rolesWithApartment.contains(role); }

    /** The regular expression a text field must match. */
    public String pattern(String field) {
        String pattern = patterns.get(field);
        if (pattern == null) throw new IllegalStateException("No pattern for " + field);
        return pattern;
    }

    /** The most photos a ticket holds for a tenant. */
    public int ticketPhotoLimit() { return ticketPhotoLimit; }

    /** The apartment statuses that need the date from which they hold. */
    public Set<String> statusesRequiringDate() { return statusesRequiringDate; }

    /** The statuses a row of an inspection may have (besides none). */
    public Set<String> rowStatuses() { return rowStatuses; }

    /** The words of the protocol PDF in German, used where a request sends none. */
    public Map<String, String> germanPdfLabels() { return germanPdfLabels; }

    public int pdfLabelMaxLength() { return pdfLabelMaxLength; }

    /** The smallest amount a person may enter. */
    public double minAmount() { return minAmount; }

    /** True for a string that may be stored as a billing document's bill type. */
    public boolean isBillTypeApiValue(String value) {
        return value != null && billTypes.stream().anyMatch(type -> type.apiValue().equals(value));
    }

    public boolean isDocumentType(String key) {
        return key != null && documentTypes.stream().anyMatch(type -> type.key().equals(key));
    }

    /** "'bill' or 'proof'": the allowed document types for an error message. */
    public String documentTypeChoice() {
        List<String> quoted = documentTypes.stream().map(type -> "'" + type.key() + "'").toList();
        if (quoted.size() == 1) return quoted.get(0);
        return String.join(", ", quoted.subList(0, quoted.size() - 1)) + " or " + quoted.get(quoted.size() - 1);
    }

    /** The stored string for a bill type key as the model wrote it; an unknown or missing key gives the fallback's. */
    public String billTypeApiValue(String rawKey) {
        if (rawKey != null) {
            String key = rawKey.trim().toLowerCase(Locale.ROOT);
            for (BillType type : billTypes) {
                if (type.key().equals(key)) return type.apiValue();
            }
        }
        return fallbackBillTypeApiValue();
    }

    /** The stored string of the bill type used when none fits, and the default of an upload. */
    public String fallbackBillTypeApiValue() {
        return billTypes.stream().filter(BillType::fallback).findFirst().orElseThrow().apiValue();
    }

    public Set<String> currencyCodes() {
        Set<String> codes = new LinkedHashSet<>();
        currencies.forEach(currency -> codes.add(currency.code()));
        return codes;
    }

    /** An alias such as LEI becomes the currency it stands for (RON); any other code is returned unchanged. */
    public String canonicalCurrency(String code) {
        for (Currency currency : currencies) {
            if (currency.aliases().contains(code)) return currency.code();
        }
        return code;
    }

    /** The currency assumed when a document names none. */
    public String defaultCurrency() {
        return currencies.stream().filter(Currency::isDefault).findFirst().orElseThrow().code();
    }

    /** The codes shown to the model as examples, in the ontology's order. */
    public List<String> promptExampleCurrencies() {
        return currencies.stream()
                .filter(currency -> currency.promptExampleOrder() != null)
                .sorted(Comparator.comparing(Currency::promptExampleOrder))
                .map(Currency::code)
                .toList();
    }
}
