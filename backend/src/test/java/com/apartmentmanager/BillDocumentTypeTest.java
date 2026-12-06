package com.apartmentmanager;

import com.apartmentmanager.model.Apartment;
import com.apartmentmanager.model.BillPayment;
import com.apartmentmanager.model.User;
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

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BillDocumentTypeTest extends AbstractIntegrationTest {

    @Autowired private BillPaymentRepository billPaymentRepository;
    @Autowired private BillPaymentService billPaymentService;
    @MockitoBean private BillExtractionService extractionService;

    private Apartment aptA;
    private Apartment aptB;

    @BeforeEach
    void setUp() {
        aptA = createApartment("Type Apt A");
        aptB = createApartment("Type Apt B");
        User tenant = userRepository.findByUsername("tenant").orElseThrow();
        tenant.setApartment(aptA);
        userRepository.save(tenant);
        entityManager.flush();
        entityManager.clear();
    }

    private BillPayment saveBill(Apartment apt, boolean uncertain) {
        BillPayment bill = new BillPayment("o.pdf", "s.pdf", "application/pdf", "Electricity", "bill", apt, null);
        bill.setDocumentTypeUncertain(uncertain);
        return billPaymentRepository.save(bill);
    }

    /** BillPaymentService fixes its upload folder at construction, so write where it will look. */
    private void writeStoredFile() throws Exception {
        Path dir = (Path) ReflectionTestUtils.getField(billPaymentService, "uploadPath");
        java.nio.file.Files.write(dir.resolve("s.pdf"), "%PDF-1.4".getBytes());
    }

    private BillPayment reload(BillPayment bill) {
        entityManager.flush();
        entityManager.clear();
        return billPaymentRepository.findById(bill.getId()).orElseThrow();
    }

    @Test
    void tenantChangesTypeOnOwnApartment_andItBecomesConfirmed() throws Exception {
        BillPayment bill = saveBill(aptA, true);

        mockMvc.perform(put("/api/bills/" + bill.getId() + "/type")
                        .header("Authorization", bearer("tenant"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"documentType\": \"proof\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.documentType").value("proof"))
                .andExpect(jsonPath("$.documentTypeUncertain").value(false));

        assertThat(reload(bill).getDocumentType()).isEqualTo("proof");
    }

    @Test
    void tenantChangesTypeOnOtherApartment_returns403AndTypeUnchanged() throws Exception {
        BillPayment bill = saveBill(aptB, true);

        mockMvc.perform(put("/api/bills/" + bill.getId() + "/type")
                        .header("Authorization", bearer("tenant"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"documentType\": \"proof\"}"))
                .andExpect(status().isForbidden());

        assertThat(reload(bill).getDocumentType()).isEqualTo("bill");
    }

    @Test
    void invalidTypeIsRejected() throws Exception {
        BillPayment bill = saveBill(aptA, true);

        mockMvc.perform(put("/api/bills/" + bill.getId() + "/type")
                        .header("Authorization", bearer("admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"documentType\": \"receipt\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void uploadWithoutTypeStartsAsUncertainBill() throws Exception {
        // Extraction runs in the background; a real Bedrock call takes seconds, so make the mock slow too.
        when(extractionService.analyze(any(Path.class), any())).thenAnswer(inv -> {
            Thread.sleep(1500);
            return new BillExtractionService.ExtractionResult("proof", "electricity", 10.0, "EUR", 0.95);
        });

        mockMvc.perform(multipart("/api/apartments/" + aptA.getId() + "/bills")
                        .file(new MockMultipartFile("file", "transfer.pdf", "application/pdf", "%PDF-1.4".getBytes()))
                        .header("Authorization", bearer("tenant")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.documentType").value("bill"))
                .andExpect(jsonPath("$.documentTypeUncertain").value(true));
    }

    @Test
    void reAnalyzeAppliesDetectedTypeOnlyWhileUnconfirmed() throws Exception {
        writeStoredFile();
        when(extractionService.analyze(any(Path.class), any()))
                .thenReturn(new BillExtractionService.ExtractionResult("proof", "electricity", 10.0, "EUR", 0.95));

        BillPayment unconfirmed = saveBill(aptA, true);
        BillPayment confirmed = saveBill(aptA, false);

        BillPayment a = billPaymentService.analyze(unconfirmed.getId());
        BillPayment b = billPaymentService.analyze(confirmed.getId());

        assertThat(a.getDocumentType()).isEqualTo("proof");
        assertThat(a.getDocumentTypeUncertain()).isFalse();
        assertThat(b.getDocumentType()).isEqualTo("bill");
    }

    @Test
    void lowConfidenceOrUnknownTypeStaysUncertain() throws Exception {
        writeStoredFile();
        when(extractionService.analyze(any(Path.class), any()))
                .thenReturn(new BillExtractionService.ExtractionResult(null, "other", 10.0, "EUR", 0.95));

        BillPayment bill = saveBill(aptA, true);
        BillPayment result = billPaymentService.analyze(bill.getId());

        assertThat(result.getDocumentType()).isEqualTo("bill");
        assertThat(result.getDocumentTypeUncertain()).isTrue();
    }
}
