package com.apartmentmanager.controller;

import com.apartmentmanager.service.ExchangeRateService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/exchange-rates")
@RequiredArgsConstructor
public class ExchangeRateController {

    private final ExchangeRateService exchangeRateService;

    /** Latest BNR reference rates, 1 EUR = rates[currency]. Any logged-in user. */
    @GetMapping
    public ResponseEntity<ExchangeRateService.Rates> get() {
        return ResponseEntity.ok(exchangeRateService.get());
    }
}
