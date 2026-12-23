package com.apartmentmanager;

import com.apartmentmanager.controller.BillPaymentController;
import com.apartmentmanager.service.BillExtractionService;
import com.apartmentmanager.knowledge.Vocabulary;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestParam;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The generated vocabulary (knowledge/ontology -> vocabulary.json) must say exactly what the code said before the
 * ontology existed: the strings stored in the database and the prompt sent to the model must not move.
 */
class VocabularyTest {

    private final Vocabulary vocabulary = Vocabulary.get();

    @Test
    void thePromptBuiltFromTheOntologyIsTheSameAsBefore() throws Exception {
        String golden = new String(getClass().getResourceAsStream("/golden-bill-prompt.txt").readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(golden, BillExtractionService.PROMPT);
    }

    @Test
    void storedBillTypeStringsDoNotChange() {
        assertEquals("Monthly Maintenance Fee", vocabulary.billTypeApiValue("maintenance"));
        assertEquals("Electricity Bill", vocabulary.billTypeApiValue("electricity"));
        assertEquals("Internet Subscription", vocabulary.billTypeApiValue("internet"));
        assertEquals("Other Payments", vocabulary.billTypeApiValue("other"));
    }

    @Test
    void anUnknownOrMissingBillTypeFallsBackToOther() {
        assertEquals("Other Payments", vocabulary.billTypeApiValue("gas"));
        assertEquals("Other Payments", vocabulary.billTypeApiValue(null));
        assertEquals("Monthly Maintenance Fee", vocabulary.billTypeApiValue("  Maintenance "), "the model's answer is trimmed and case-insensitive");
        assertEquals("Other Payments", vocabulary.fallbackBillTypeApiValue());
        assertEquals("Other Payments", BillExtractionService.OTHER_BILL_TYPE);
    }

    @Test
    void documentTypesAreBillAndProof() {
        assertEquals(List.of("bill", "proof"), vocabulary.documentTypes().stream().map(Vocabulary.DocumentType::key).toList());
        assertTrue(vocabulary.isDocumentType("bill"));
        assertTrue(vocabulary.isDocumentType("proof"));
        assertFalse(vocabulary.isDocumentType("receipt"));
        assertFalse(vocabulary.isDocumentType(null));
        assertEquals("'bill' or 'proof'", vocabulary.documentTypeChoice());
    }

    @Test
    void currenciesIncludeGbpAndReadLeiAsRon() {
        assertEquals(Set.of("EUR", "RON", "USD", "GBP", "CHF"), vocabulary.currencyCodes());
        assertEquals("RON", vocabulary.canonicalCurrency("LEI"));
        assertEquals("RON", vocabulary.canonicalCurrency("LEU"));
        assertEquals("CHF", vocabulary.canonicalCurrency("CHF"));
        assertEquals("EUR", vocabulary.defaultCurrency());
        assertEquals(List.of("EUR", "RON", "USD", "CHF"), vocabulary.promptExampleCurrencies());
    }

    @Test
    void everyUserVisibleWordIsTranslatedIntoAllFiveLanguages() {
        List<String> languages = List.of("en", "de", "it", "fr", "ro");
        for (Vocabulary.DocumentType type : vocabulary.documentTypes()) {
            assertEquals(Set.copyOf(languages), type.labels().keySet(), "labels of document type " + type.key());
        }
        for (Vocabulary.BillType type : vocabulary.billTypes()) {
            assertEquals(Set.copyOf(languages), type.labels().keySet(), "labels of bill type " + type.key());
        }
    }

    /** An annotation default must be a compile-time constant, so the upload endpoint keeps its own literal; this keeps it honest. */
    @Test
    void theUploadEndpointDefaultsToTheFallbackBillType() {
        Method upload = null;
        for (Method method : BillPaymentController.class.getDeclaredMethods()) {
            if (method.getName().equals("uploadBill")) upload = method;
        }
        assertNotNull(upload);
        for (Parameter parameter : upload.getParameters()) {
            if (parameter.getName().equals("billType")) {
                assertEquals(vocabulary.fallbackBillTypeApiValue(), parameter.getAnnotation(RequestParam.class).defaultValue());
                return;
            }
        }
        fail("uploadBill has no billType parameter (is -parameters on?)");
    }

    /** The backend and the frontend read the same generated file; both copies must be identical. */
    @Test
    void theBackendAndFrontendCopiesOfTheVocabularyAreIdentical() throws Exception {
        Path backend = Path.of("src/main/resources/vocabulary.json");
        Path frontend = Path.of("../frontend/src/generated/vocabulary.json");
        assertTrue(Files.exists(backend), "run `npm run generate` in knowledge/");
        assertTrue(Files.exists(frontend), "run `npm run generate` in knowledge/");
        assertEquals(Files.readString(backend).replace("\r\n", "\n"), Files.readString(frontend).replace("\r\n", "\n"),
                "vocabulary.json differs between backend and frontend: run `npm run generate` in knowledge/");
    }
}
