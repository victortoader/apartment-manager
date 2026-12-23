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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What billing document uploads and amount corrections accept, and what analysis does to a hand-corrected amount. */
class BillingInputTest extends AbstractIntegrationTest {

    @Autowired private BillPaymentRepository billPaymentRepository;
    @Autowired private BillPaymentService billPaymentService;
    @MockitoBean private BillExtractionService extractionService;

    private Apartment apartment;

    @BeforeEach
    void setUp() {
        apartment = createApartment("Cases Apt");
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
    void uploadsOutsideTheConstraintsAreRejectedAndNotStored() throws Exception {
        for (String[] param : new String[][]{{"documentType", "receipt"}, {"billType", "Gas"}}) {
            var request = multipart("/api/apartments/" + apartment.getId() + "/bills")
                    .file(new MockMultipartFile("file", "x.pdf", "application/pdf", "%PDF-1.4".getBytes()));
            request.param(param[0], param[1]);

            mockMvc.perform(request.header("Authorization", bearer("owner")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").isNotEmpty());
        }
        assertThat(billPaymentRepository.findByApartmentIdWithUploader(apartment.getId())).isEmpty();
    }

    @Test
    void amountUpdatesOutsideTheConstraintsAreRejectedAndChangeNothing() throws Exception {
        BillPayment bill = saveBill();
        for (String json : List.of("{\"amount\": -1}", "{\"amount\": \"12\"}", "{\"amount\": 1, \"currency\": \"HUF\"}", "{\"amount\": 1, \"currency\": 5}")) {
            mockMvc.perform(put("/api/bills/" + bill.getId() + "/amount")
                            .header("Authorization", bearer("owner"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json))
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
