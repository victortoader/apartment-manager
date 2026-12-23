package com.apartmentmanager.service;

import com.apartmentmanager.knowledge.Vocabulary;
import com.apartmentmanager.model.Apartment;
import com.apartmentmanager.model.BillPayment;
import com.apartmentmanager.model.User;
import com.apartmentmanager.repository.BillPaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

@Service
public class BillPaymentService {

    private static final Logger log = LoggerFactory.getLogger(BillPaymentService.class);
    private static final long OCR_TIMEOUT_MINUTES = 3;

    private final BillPaymentRepository billPaymentRepository;
    private final BillExtractionService extractionService;
    private final EmailNotificationService emailNotificationService;
    private final Path uploadPath;
    private final ExecutorService ocrExecutor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "ocr-worker");
        t.setDaemon(true);
        return t;
    });

    public BillPaymentService(BillPaymentRepository billPaymentRepository, BillExtractionService extractionService, EmailNotificationService emailNotificationService) {
        this.billPaymentRepository = billPaymentRepository;
        this.extractionService = extractionService;
        this.emailNotificationService = emailNotificationService;
        String uploadDir = System.getProperty("app.upload.dir", "uploads");
        this.uploadPath = Paths.get(uploadDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(uploadPath);
        } catch (IOException e) {
            throw new RuntimeException("Could not create upload directory", e);
        }
    }

    public BillPayment uploadFromBytes(Apartment apartment, User user, byte[] data, String originalName, String contentType, String billType, String documentType) throws IOException {
        String ext = "";
        if (originalName != null && originalName.contains(".")) {
            ext = originalName.substring(originalName.lastIndexOf("."));
        }
        String storedName = UUID.randomUUID() + ext;
        Path filePath = uploadPath.resolve(storedName);
        Files.write(filePath, data);

        // A null documentType means "detect it": it starts as a bill and the extraction below corrects it.
        boolean autoDetect = documentType == null || documentType.isBlank();
        BillPayment bill = new BillPayment(originalName, storedName, contentType, billType, autoDetect ? "bill" : documentType, apartment, user);
        bill.setDocumentTypeUncertain(autoDetect);
        bill = billPaymentRepository.save(bill);

        emailNotificationService.notifyDocumentUploaded(apartment, bill);

        final BillPayment billRef = bill;
        final Path filePathRef = filePath;
        CompletableFuture.runAsync(() -> {
            try {
                BillExtractionService.ExtractionResult result = extractionService.analyze(filePathRef, billRef.getContentType());
                // Read the row again: the user may have corrected or deleted it while the model was reading.
                billPaymentRepository.findById(billRef.getId()).ifPresent(current -> {
                    applyResult(current, result);
                    billPaymentRepository.save(current);
                    log.info("Extraction for bill #{}: type={} amount={} {} confidence={}", current.getId(), current.getDocumentType(), result.getAmount(), result.getCurrency(), result.getConfidence());
                });
            } catch (Exception e) {
                log.warn("Auto-OCR failed for bill #{}", billRef.getId(), e);
                markOcrFailed(billRef.getId());
            }
        }, ocrExecutor).orTimeout(OCR_TIMEOUT_MINUTES, TimeUnit.MINUTES)
          .exceptionally(ex -> {
              log.warn("Auto-OCR timed out for bill #{} after {} minutes", billRef.getId(), OCR_TIMEOUT_MINUTES);
              markOcrFailed(billRef.getId());
              return null;
          });

        return bill;
    }

    private void markOcrFailed(Long id) {
        billPaymentRepository.findById(id).ifPresent(current -> {
            current.setOcrFailed(true);
            billPaymentRepository.save(current);
        });
    }

    public BillPayment findById(Long id) {
        return billPaymentRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Billing document not found"));
    }

    public List<BillPayment> findByApartmentId(Long apartmentId) {
        return billPaymentRepository.findByApartmentIdWithUploader(apartmentId);
    }

    public void delete(Long id) {
        BillPayment bill = billPaymentRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Bill payment not found"));
        try {
            Path filePath = uploadPath.resolve(bill.getStoredFileName());
            Files.deleteIfExists(filePath);
        } catch (IOException e) {
            // ignore
        }
        billPaymentRepository.deleteById(id);
    }

    public Path load(String storedFileName) {
        return PhotoStorageService.resolveInside(uploadPath, storedFileName);
    }

    public java.util.Optional<BillPayment> findByStoredFileName(String storedFileName) {
        return billPaymentRepository.findByStoredFileName(storedFileName);
    }

    public BillPayment analyze(Long id) throws IOException {
        BillPayment bill = billPaymentRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Bill payment not found"));

        Path filePath = uploadPath.resolve(bill.getStoredFileName());
        if (!Files.exists(filePath)) {
            throw new RuntimeException("Bill file not found on disk");
        }

        BillExtractionService.ExtractionResult result = extractionService.analyze(filePath, bill.getContentType());
        BillPayment current = findById(id); // again, for a correction made while the model was reading
        applyResult(current, result);

        return billPaymentRepository.save(current);
    }

    /** Stores what was extracted. An amount corrected by hand and a document type confirmed by the user are kept. */
    private void applyResult(BillPayment bill, BillExtractionService.ExtractionResult result) {
        if (!Boolean.TRUE.equals(bill.getAmountConfirmed())) {
            bill.setExtractedAmount(result.getAmount());
            bill.setExtractedCurrency(result.getCurrency());
            bill.setOcrConfidence(result.getConfidence());
        }
        bill.setOcrFailed(false);
        // The bill type (see the ontology: maintenance, electricity, internet, other) is detected too, but never replaces one that is already set.
        if (result.getBillType() != null && (bill.getBillType() == null || BillExtractionService.OTHER_BILL_TYPE.equals(bill.getBillType()))) {
            bill.setBillType(result.getBillType());
        }
        if (Boolean.TRUE.equals(bill.getDocumentTypeUncertain())) {
            if (result.getDocumentType() != null) bill.setDocumentType(result.getDocumentType());
            bill.setDocumentTypeUncertain(result.getDocumentType() == null || result.getConfidence() < Vocabulary.get().rules().typeConfirmedFrom());
        }
    }

    public BillPayment updateDocumentType(Long id, String documentType) {
        if (!Vocabulary.get().isDocumentType(documentType)) {
            throw new IllegalArgumentException("documentType must be " + Vocabulary.get().documentTypeChoice());
        }
        BillPayment bill = billPaymentRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Bill payment not found"));
        bill.setDocumentType(documentType);
        bill.setDocumentTypeUncertain(false);
        return billPaymentRepository.save(bill);
    }

    public BillPayment updateAmount(Long id, Double amount, String currency) {
        BillPayment bill = billPaymentRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Bill payment not found"));
        bill.setExtractedAmount(amount);
        if (currency != null) bill.setExtractedCurrency(currency);
        bill.setAmountConfirmed(amount != null); // removing the amount lets the next analysis fill it again
        return billPaymentRepository.save(bill);
    }
}
