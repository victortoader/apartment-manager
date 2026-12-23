package com.apartmentmanager.controller;

import com.apartmentmanager.audit.Audited;
import com.apartmentmanager.model.Apartment;
import com.apartmentmanager.model.BillPayment;
import com.apartmentmanager.model.User;
import com.apartmentmanager.repository.UserRepository;
import com.apartmentmanager.service.ApartmentService;
import com.apartmentmanager.service.BillPaymentService;
import com.apartmentmanager.knowledge.Vocabulary;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import jakarta.servlet.http.HttpServletRequest;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class BillPaymentController {

    private final BillPaymentService billPaymentService;
    private final ApartmentService apartmentService;
    private final UserRepository userRepository;

    @GetMapping("/apartments/{id}/bills")
    public ResponseEntity<List<BillPayment>> getBills(@PathVariable Long id, Authentication auth) {
        User user = userRepository.findByUsername(auth.getName()).orElseThrow();
        Apartment apartment = apartmentService.findById(id);

        if (user.getRole() == com.apartmentmanager.model.Role.TENANT) {
            if (user.getApartment() == null || !user.getApartment().getId().equals(id)) {
                return ResponseEntity.status(403).build();
            }
        }

        return ResponseEntity.ok(billPaymentService.findByApartmentId(id));
    }

    @Audited(action = "BILL_UPLOADED", message = "Uploaded bill for apartment #{id} ({billType}): {file.originalFilename}")
    @PostMapping("/apartments/{id}/bills")
    public ResponseEntity<?> uploadBill(@PathVariable Long id,
                                                    @RequestParam("file") MultipartFile file,
                                                    @RequestParam(value = "billType", defaultValue = "Other Payments") String billType,
                                                    @RequestParam(value = "documentType", required = false) String documentType,
                                                    Authentication auth) {
        User user = userRepository.findByUsername(auth.getName()).orElseThrow();

        if (user.getRole() == com.apartmentmanager.model.Role.TENANT) {
            if (user.getApartment() == null || !user.getApartment().getId().equals(id)) {
                return ResponseEntity.status(403).build();
            }
        } else if (user.getRole() != com.apartmentmanager.model.Role.OWNER && user.getRole() != com.apartmentmanager.model.Role.ADMIN) {
            return ResponseEntity.status(403).build();
        }

        Vocabulary vocabulary = Vocabulary.get();
        if (documentType != null && !documentType.isBlank() && !vocabulary.isDocumentType(documentType)) {
            return badRequest("documentType must be " + vocabulary.documentTypeChoice());
        }
        if (!vocabulary.isBillTypeApiValue(billType)) {
            return badRequest("Unknown billType");
        }

        try {
            Apartment apartment = apartmentService.findById(id);
            BillPayment bill = billPaymentService.uploadFromBytes(apartment, user, file.getBytes(), file.getOriginalFilename(), file.getContentType(), billType, documentType);
            return ResponseEntity.ok(bill);
        } catch (IOException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    @GetMapping("/bills/{fileName}")
    public ResponseEntity<Resource> getBillFile(@PathVariable String fileName, Authentication auth) {
        BillPayment billingDocument = billPaymentService.findByStoredFileName(fileName).orElse(null);
        if (billingDocument == null) {
            return ResponseEntity.notFound().build();
        }

        User user = userRepository.findByUsername(auth.getName()).orElseThrow();
        if (user.getRole() == com.apartmentmanager.model.Role.TENANT) {
            Long billingDocumentApartmentId = billingDocument.getApartment().getId();
            if (user.getApartment() == null || !user.getApartment().getId().equals(billingDocumentApartmentId)) {
                return ResponseEntity.status(403).build();
            }
        }

        try {
            Path filePath = billPaymentService.load(fileName);
            Resource resource = new UrlResource(filePath.toUri());
            if (resource.exists()) {
                String contentType = "application/octet-stream";
                if (fileName.toLowerCase().endsWith(".pdf")) contentType = "application/pdf";
                else if (fileName.toLowerCase().endsWith(".jpg") || fileName.toLowerCase().endsWith(".jpeg")) contentType = "image/jpeg";
                else if (fileName.toLowerCase().endsWith(".png")) contentType = "image/png";

                return ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(contentType))
                        .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                        .body(resource);
            }
            return ResponseEntity.notFound().build();
        } catch (Exception e) {
            return ResponseEntity.notFound().build();
        }
    }

    @Audited(action = "BILL_DELETED", message = "Deleted bill #{id}")
    @DeleteMapping("/bills/{id}")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<Void> deleteBill(@PathVariable Long id) {
        billPaymentService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @Audited(action = "BILL_ANALYZED", message = "Analyzed bill #{id} - extracted: {result.extractedAmount}")
    @PostMapping("/bills/{id}/analyze")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<?> analyzeBill(@PathVariable Long id) {
        try {
            BillPayment bill = billPaymentService.analyze(id);
            return ResponseEntity.ok(bill);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Audited(action = "BILL_TYPE_UPDATED", message = "Updated bill #{id} document type to: {body['documentType']}")
    @PutMapping("/bills/{id}/type")
    public ResponseEntity<?> updateBillType(@PathVariable Long id,
                                            @RequestBody Map<String, String> body,
                                            Authentication auth) {
        User user = userRepository.findByUsername(auth.getName()).orElseThrow();

        if (user.getRole() == com.apartmentmanager.model.Role.TENANT) {
            Long billingDocumentApartmentId = billPaymentService.findById(id).getApartment().getId();
            if (user.getApartment() == null || !user.getApartment().getId().equals(billingDocumentApartmentId)) {
                return ResponseEntity.status(403).build();
            }
        }

        String documentType = body.get("documentType");
        if (!Vocabulary.get().isDocumentType(documentType)) {
            return ResponseEntity.badRequest().body(Map.of("error", "documentType must be " + Vocabulary.get().documentTypeChoice()));
        }
        return ResponseEntity.ok(billPaymentService.updateDocumentType(id, documentType));
    }

    @Audited(action = "BILL_AMOUNT_UPDATED", message = "Updated bill #{id} amount to: {body['amount']} {body['currency']}")
    @PutMapping("/bills/{id}/amount")
    public ResponseEntity<?> updateBillAmount(@PathVariable Long id,
                                              @RequestBody Map<String, Object> body,
                                              Authentication auth) {
        User user = userRepository.findByUsername(auth.getName()).orElseThrow();

        if (user.getRole() == com.apartmentmanager.model.Role.TENANT) {
            Long billingDocumentApartmentId = billPaymentService.findById(id).getApartment().getId();
            if (user.getApartment() == null || !user.getApartment().getId().equals(billingDocumentApartmentId)) {
                return ResponseEntity.status(403).build();
            }
        }

        Vocabulary vocabulary = Vocabulary.get();
        Double amount = null;
        Object amountValue = body.get("amount");
        if (amountValue != null) {
            if (!(amountValue instanceof Number n) || !Double.isFinite(n.doubleValue()) || n.doubleValue() < vocabulary.minAmount()) {
                return badRequest("amount must be a number of at least " + vocabulary.minAmount());
            }
            amount = n.doubleValue();
        }
        String currency = null;
        Object currencyValue = body.get("currency");
        if (currencyValue != null) {
            if (!(currencyValue instanceof String s)) {
                return badRequest("currency must be a text");
            }
            if (!s.isBlank()) {
                currency = vocabulary.canonicalCurrency(s.trim().toUpperCase(Locale.ROOT));
                if (!vocabulary.currencyCodes().contains(currency)) {
                    return badRequest("currency must be one of " + String.join(", ", vocabulary.currencyCodes()));
                }
            }
        }

        BillPayment bill = billPaymentService.updateAmount(id, amount, currency);
        return ResponseEntity.ok(bill);
    }

    private static ResponseEntity<Map<String, String>> badRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of("error", message));
    }
}
