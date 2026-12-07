package com.apartmentmanager.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "bill_payments")
public class BillPayment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String originalFileName;

    private String storedFileName;

    private String contentType;

    private String billType;

    /** "bill" or "proof". Detected automatically on upload, correctable by the user. */
    private String documentType;

    /** True while the detected document type is a guess the user has not confirmed. */
    private Boolean documentTypeUncertain = false;

    private Double extractedAmount;

    /** True once a person has entered the amount; analysis then keeps amount and currency. Null on older rows. */
    private Boolean amountConfirmed = false;

    private String extractedCurrency;

    private Double ocrConfidence;

    private Boolean ocrFailed = false;

    private LocalDateTime uploadDate = LocalDateTime.now();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "apartment_id")
    @JsonIgnore
    private Apartment apartment;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "uploaded_by_id")
    private User uploadedBy;

    public BillPayment(String originalFileName, String storedFileName, String contentType, String billType, String documentType, Apartment apartment, User uploadedBy) {
        this.originalFileName = originalFileName;
        this.storedFileName = storedFileName;
        this.contentType = contentType;
        this.billType = billType;
        this.documentType = documentType;
        this.apartment = apartment;
        this.uploadedBy = uploadedBy;
    }
}
