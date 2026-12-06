package com.apartmentmanager;

import com.apartmentmanager.service.ExchangeRateService;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ExchangeRateTest extends AbstractIntegrationTest {

    private static final String BNR_XML = """
            <?xml version="1.0" encoding="utf-8"?>
            <DataSet xmlns="https://www.bnr.ro/xsd"><Header><Publisher>National Bank of Romania</Publisher><PublishingDate>2026-12-04</PublishingDate></Header>
            <Body><Subject>Reference rates</Subject><OrigCurrency>RON</OrigCurrency><Cube date="2026-12-04">
              <Rate currency="CHF">5.7995</Rate>
              <Rate currency="EUR">5.3489</Rate>
              <Rate currency="HUF" multiplier="100">1.4456</Rate>
              <Rate currency="USD">4.9545</Rate>
              <Rate currency="XAU">580.7963</Rate>
            </Cube></Body></DataSet>
            """;

    @MockitoBean private ExchangeRateService exchangeRateService;

    @Test
    void parsesBnrFeedIntoEurBasedRates() throws Exception {
        var rates = ExchangeRateService.parse(BNR_XML);
        assertThat(rates.base()).isEqualTo("EUR");
        assertThat(rates.source()).isEqualTo("BNR");
        assertThat(rates.date()).isEqualTo("2026-12-04");
        // 1 EUR = 5.3489 RON, straight from BNR
        assertThat(rates.rates().get("RON")).isEqualTo(5.3489);
        // 1 EUR = 5.3489 / 4.9545 USD and 5.3489 / 5.7995 CHF
        assertThat(rates.rates().get("USD")).isCloseTo(5.3489 / 4.9545, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(rates.rates().get("CHF")).isCloseTo(5.3489 / 5.7995, org.assertj.core.data.Offset.offset(1e-9));
        // quoted per 100 units
        assertThat(rates.rates().get("HUF")).isCloseTo(5.3489 / 0.014456, org.assertj.core.data.Offset.offset(1e-6));
        assertThat(rates.rates()).doesNotContainKeys("EUR", "XAU");
    }

    @Test
    void parsesBnrFeedWhateverTheNamespace() throws Exception {
        var rates = ExchangeRateService.parse(BNR_XML.replace("https://www.bnr.ro/xsd", "http://www.bnr.ro/xsd"));
        assertThat(rates.rates().get("RON")).isEqualTo(5.3489);
    }

    @Test
    void rejectsFeedWithoutRatesOrWithDoctype() {
        assertThatThrownBy(() -> ExchangeRateService.parse("<DataSet><Cube date=\"2026-12-04\"/></DataSet>")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ExchangeRateService.parse("<!DOCTYPE x [<!ENTITY e 'v'>]><Cube/>")).isNotNull();
    }

    @Test
    void endpointReturnsRatesForLoggedInUser() throws Exception {
        when(exchangeRateService.get()).thenReturn(new ExchangeRateService.Rates("EUR", "2026-12-04", "BNR", Map.of("RON", 5.3489)));

        mockMvc.perform(get("/api/exchange-rates").header("Authorization", bearer("tenant")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.base").value("EUR"))
                .andExpect(jsonPath("$.date").value("2026-12-04"))
                .andExpect(jsonPath("$.rates.RON").value(5.3489));
    }

    @Test
    void endpointNeedsLogin() throws Exception {
        mockMvc.perform(get("/api/exchange-rates")).andExpect(status().isForbidden());
    }
}
