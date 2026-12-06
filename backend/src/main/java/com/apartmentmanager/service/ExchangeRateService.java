package com.apartmentmanager.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;

/**
 * Official daily reference rates of the National Bank of Romania (BNR), exposed as "1 EUR = x units of currency".
 * BNR publishes the RON value of each currency once per banking day (about 13:00), so the rates are cached for a few
 * hours (BNR asks clients not to call the feed on every request); if a refresh fails the last known rates are kept.
 */
@Service
public class ExchangeRateService {

    private static final Logger log = LoggerFactory.getLogger(ExchangeRateService.class);
    private static final Duration CACHE_TTL = Duration.ofHours(4);

    private final boolean enabled;
    private final String url;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private volatile Rates cached;
    private volatile Instant fetchedAt = Instant.EPOCH;

    public ExchangeRateService(
            @Value("${app.exchange-rates.enabled:true}") boolean enabled,
            @Value("${app.exchange-rates.url:https://curs.bnr.ro/nbrfxrates.xml}") String url) {
        this.enabled = enabled;
        this.url = url;
    }

    /** The latest rates, or empty rates when disabled or when none have ever been fetched. */
    public Rates get() {
        if (!enabled) return Rates.EMPTY;
        if (cached == null || fetchedAt.plus(CACHE_TTL).isBefore(Instant.now())) {
            refresh();
        }
        return cached != null ? cached : Rates.EMPTY;
    }

    private synchronized void refresh() {
        if (cached != null && fetchedAt.plus(CACHE_TTL).isAfter(Instant.now())) return; // another thread refreshed
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                    .header("User-Agent", "apartment-manager").GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) throw new IllegalStateException("HTTP " + response.statusCode());
            cached = parse(response.body());
            log.info("Exchange rates refreshed: {} currencies, date {}", cached.rates().size(), cached.date());
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            log.warn("Could not refresh exchange rates ({}); {}", e.getMessage(),
                    cached != null ? "keeping the rates of " + cached.date() : "no rates available");
        }
        // Also on failure: don't retry on every request, wait a bit.
        fetchedAt = cached != null ? Instant.now() : Instant.now().minus(CACHE_TTL).plusSeconds(60);
    }

    /** Currencies BNR lists that are not real currencies. */
    private static final java.util.Set<String> SKIP = java.util.Set.of("XAU", "XDR");

    /**
     * Parses the BNR nbrfxrates XML (RON per unit, or per 'multiplier' units) into "1 EUR = x" rates.
     * Element names are matched without their namespace, which BNR has changed before.
     */
    public static Rates parse(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));

        String date = null;
        NodeList cubes = doc.getElementsByTagName("Cube");
        if (cubes.getLength() > 0) date = ((Element) cubes.item(0)).getAttribute("date");

        Map<String, Double> ronPerUnit = new TreeMap<>();
        NodeList rateNodes = doc.getElementsByTagName("Rate");
        for (int i = 0; i < rateNodes.getLength(); i++) {
            Element rate = (Element) rateNodes.item(i);
            String code = rate.getAttribute("currency");
            if (code.isEmpty() || SKIP.contains(code)) continue;
            double multiplier = rate.hasAttribute("multiplier") ? Double.parseDouble(rate.getAttribute("multiplier")) : 1.0;
            double value = Double.parseDouble(rate.getTextContent().trim()) / multiplier;
            if (value > 0) ronPerUnit.put(code, value);
        }
        Double ronPerEur = ronPerUnit.get("EUR");
        if (ronPerEur == null) throw new IllegalStateException("no EUR rate in the feed");

        // 1 EUR = ronPerEur RON, and = ronPerEur / ronPerUnit(C) units of C.
        Map<String, Double> rates = new TreeMap<>();
        rates.put("RON", ronPerEur);
        ronPerUnit.forEach((code, ron) -> { if (!code.equals("EUR")) rates.put(code, ronPerEur / ron); });
        return new Rates("EUR", date, "BNR", rates);
    }

    /** 1 {@code base} = {@code rates.get(code)} units of that currency. */
    public record Rates(String base, String date, String source, Map<String, Double> rates) {
        static final Rates EMPTY = new Rates("EUR", null, "BNR", Map.of());
    }
}
