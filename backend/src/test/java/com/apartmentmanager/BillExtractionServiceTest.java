package com.apartmentmanager;

import com.apartmentmanager.service.BillExtractionService;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BillExtractionServiceTest {

    @Test
    void parsesPlainJson() throws IOException {
        var r = BillExtractionService.parse("{\"documentType\": \"bill\", \"amount\": 123.45, \"currency\": \"ron\", \"confidence\": 0.9}");
        assertThat(r.documentType()).isEqualTo("bill");
        assertThat(r.amount()).isEqualTo(123.45);
        assertThat(r.currency()).isEqualTo("RON");
        assertThat(r.confidence()).isEqualTo(0.9);
    }

    @Test
    void mapsBillTypeToStoredLabel() throws IOException {
        assertThat(BillExtractionService.parse("{\"billType\": \"electricity\", \"amount\": 1}").billType()).isEqualTo("Electricity Bill");
        assertThat(BillExtractionService.parse("{\"billType\": \"maintenance\", \"amount\": 1}").billType()).isEqualTo("Monthly Maintenance Fee");
        assertThat(BillExtractionService.parse("{\"billType\": \"internet\", \"amount\": 1}").billType()).isEqualTo("Internet Subscription");
        assertThat(BillExtractionService.parse("{\"billType\": \"gas\", \"amount\": 1}").billType()).isEqualTo("Other Payments");
        assertThat(BillExtractionService.parse("{\"amount\": 1}").billType()).isEqualTo("Other Payments");
    }

    @Test
    void parsesProof() throws IOException {
        var r = BillExtractionService.parse("{\"documentType\": \"Proof\", \"amount\": 80, \"currency\": \"EUR\", \"confidence\": 0.95}");
        assertThat(r.documentType()).isEqualTo("proof");
    }

    @Test
    void unknownOrMissingTypeIsNull() throws IOException {
        assertThat(BillExtractionService.parse("{\"documentType\": \"unknown\", \"amount\": 1, \"currency\": \"EUR\"}").documentType()).isNull();
        assertThat(BillExtractionService.parse("{\"documentType\": \"receipt\", \"amount\": 1, \"currency\": \"EUR\"}").documentType()).isNull();
        assertThat(BillExtractionService.parse("{\"amount\": 1, \"currency\": \"EUR\"}").documentType()).isNull();
    }

    @Test
    void parsesJsonWrappedInMarkdown() throws IOException {
        var r = BillExtractionService.parse("```json\n{\"documentType\": \"bill\", \"amount\": 80, \"currency\": \"EUR\", \"confidence\": 1}\n```");
        assertThat(r.amount()).isEqualTo(80.0);
        assertThat(r.currency()).isEqualTo("EUR");
    }

    @Test
    void nullAmountGivesLowConfidence() throws IOException {
        var r = BillExtractionService.parse("{\"documentType\": \"bill\", \"amount\": null, \"currency\": \"EUR\", \"confidence\": 0.9}");
        assertThat(r.amount()).isNull();
        assertThat(r.confidence()).isLessThanOrEqualTo(0.3);
    }

    @Test
    void negativeAmountBecomesPositive() throws IOException {
        assertThat(BillExtractionService.parse("{\"amount\": -50.5, \"currency\": \"CHF\"}").amount()).isEqualTo(50.5);
    }

    @Test
    void garbageThrows() {
        assertThatThrownBy(() -> BillExtractionService.parse("I cannot read this")).isInstanceOf(IOException.class);
    }

    @Test
    void promptAsksForTypeAndBothAmountMeanings() {
        assertThat(BillExtractionService.PROMPT).contains("\"proof\"").contains("\"bill\"").contains("NEEDS TO BE PAID").contains("PAID");
    }
}
