package com.apartmentmanager;

import com.apartmentmanager.service.BillExtractionService;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BillExtractionServiceTest {

    @Test
    void parsesPlainJson() throws IOException {
        var r = BillExtractionService.parse("{\"amount\": 123.45, \"currency\": \"ron\", \"confidence\": 0.9}");
        assertThat(r.amount()).isEqualTo(123.45);
        assertThat(r.currency()).isEqualTo("RON");
        assertThat(r.confidence()).isEqualTo(0.9);
    }

    @Test
    void parsesJsonWrappedInMarkdown() throws IOException {
        var r = BillExtractionService.parse("```json\n{\"amount\": 80, \"currency\": \"EUR\", \"confidence\": 1}\n```");
        assertThat(r.amount()).isEqualTo(80.0);
        assertThat(r.currency()).isEqualTo("EUR");
    }

    @Test
    void nullAmountGivesLowConfidence() throws IOException {
        var r = BillExtractionService.parse("{\"amount\": null, \"currency\": \"EUR\", \"confidence\": 0.9}");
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
    void promptDependsOnDocumentType() {
        assertThat(BillExtractionService.prompt("proof")).contains("PAID");
        assertThat(BillExtractionService.prompt("bill")).contains("NEEDS TO BE PAID");
    }
}
