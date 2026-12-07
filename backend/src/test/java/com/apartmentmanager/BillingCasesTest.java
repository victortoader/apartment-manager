package com.apartmentmanager;

import com.apartmentmanager.model.Apartment;
import com.apartmentmanager.model.BillPayment;
import com.apartmentmanager.repository.BillPaymentRepository;
import com.apartmentmanager.service.BillExtractionService;
import com.apartmentmanager.service.BillPaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The backend half of knowledge/cases/billing.json, plus what happens to a hand-corrected amount. */
class BillingCasesTest extends AbstractIntegrationTest {

    @Autowired private BillPaymentRepository billPaymentRepository;
    @Autowired private BillPaymentService billPaymentService;
    @MockitoBean private BillExtractionService extractionService;

    private Apartment apartment;

    @BeforeEach
    void setUp() {
        apartment = createApartment("Cases Apt");
    }

    private JsonNode cases(String name) throws Exception {
        return objectMapper.readTree(Files.readString(Path.of("../knowledge/cases/billing.json"))).get(name);
    }

    /** A stored billing document with its file, so it can be analyzed. */
    private BillPayment saveBill() throws Exception {
        Path uploads = (Path) ReflectionTestUtils.getField(billPaymentService, "uploadPath");
        Files.write(uploads.resolve("case.pdf"), "%PDF-1.4".getBytes());
        BillPayment bill = new BillPayment("o.pdf", "case.pdf", "application/pdf", "Other Payments", "bill", apartment, null);
        bill.setDocumentTypeUncertain(true);
        return billPaymentRepository.save(bill);
    }

    private void modelReads(String documentType, Double amount, String currency, double confidence) throws Exception {
        when(extractionService.analyze(any(Path.class), any()))
                .thenReturn(new BillExtractionService.ExtractionResult(documentType, "Other Payments", amount, currency, confidence));
    }

    private void correct(BillPayment bill, String json) throws Exception {
        mockMvc.perform(put("/api/bills/" + bill.getId() + "/amount")
                        .header("Authorization", bearer("owner"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk());
    }

    @Test
    void theDocumentTypeIsConfirmedFromTheThresholdOfTheOntology() throws Exception {
        for (JsonNode item : cases("typeConfirmation")) {
            String detected = item.get("detected").isNull() ? null : item.get("detected").asString();
            modelReads(detected, 10.0, "EUR", item.get("confidence").asDouble());

            BillPayment result = billPaymentService.analyze(saveBill().getId());

            assertThat(result.getDocumentTypeUncertain()).as(item.toString()).isEqualTo(item.get("stillUncertain").asBoolean());
        }
    }

    @Test
    void uploadsOutsideTheConstraintsAreRejectedAndNotStored() throws Exception {
        for (JsonNode item : cases("rejectedUploads")) {
            var request = multipart("/api/apartments/" + apartment.getId() + "/bills")
                    .file(new MockMultipartFile("file", "x.pdf", "application/pdf", "%PDF-1.4".getBytes()));
            item.properties().forEach(entry -> request.param(entry.getKey(), entry.getValue().asString()));

            mockMvc.perform(request.header("Authorization", bearer("owner")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").isNotEmpty());
        }
        assertThat(billPaymentRepository.findByApartmentIdWithUploader(apartment.getId())).isEmpty();
    }

    @Test
    void amountUpdatesOutsideTheConstraintsAreRejectedAndChangeNothing() throws Exception {
        BillPayment bill = saveBill();
        for (JsonNode item : cases("rejectedAmountUpdates")) {
            mockMvc.perform(put("/api/bills/" + bill.getId() + "/amount")
                            .header("Authorization", bearer("owner"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(item.asString()))
                    .andExpect(status().isBadRequest());
        }
        assertThat(billPaymentService.findById(bill.getId()).getExtractedAmount()).isNull();
    }

    @Test
    void anAliasIsStoredAsItsCurrency() throws Exception {
        BillPayment bill = saveBill();

        correct(bill, "{\"amount\": 5, \"currency\": \"lei\"}");

        assertThat(billPaymentService.findById(bill.getId()).getExtractedCurrency()).isEqualTo("RON");
    }

    @Test
    void analysisKeepsAnAmountCorrectedByHand() throws Exception {
        BillPayment bill = saveBill();
        correct(bill, "{\"amount\": 55.5, \"currency\": \"CHF\"}");
        modelReads("proof", 99.0, "EUR", 0.95);

        BillPayment result = billPaymentService.analyze(bill.getId());

        assertThat(result.getExtractedAmount()).isEqualTo(55.5);
        assertThat(result.getExtractedCurrency()).isEqualTo("CHF");
        assertThat(result.getDocumentType()).as("the type was not confirmed, so it still follows the model").isEqualTo("proof");
    }

    @Test
    void removingTheAmountLetsAnalysisFillItAgain() throws Exception {
        BillPayment bill = saveBill();
        correct(bill, "{\"amount\": 55.5}");
        correct(bill, "{\"amount\": null}");
        modelReads("bill", 99.0, "EUR", 0.95);

        assertThat(billPaymentService.analyze(bill.getId()).getExtractedAmount()).isEqualTo(99.0);
    }
}
