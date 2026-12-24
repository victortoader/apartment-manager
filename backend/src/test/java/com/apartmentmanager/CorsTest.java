package com.apartmentmanager;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cross-origin requests are allowed only from the origins in {@code app.cors.allowed-origins}. */
@TestPropertySource(properties = "app.cors.allowed-origins=https://apartments.example, http://localhost:3000")
class CorsTest extends AbstractIntegrationTest {

    private static final String OWN = "https://apartments.example";
    private static final String EVIL = "https://evil.example";

    @Test
    void aPreflightFromTheAppsOwnOriginIsAllowed() throws Exception {
        mockMvc.perform(options("/api/apartments")
                        .header("Origin", OWN)
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "authorization"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", OWN))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
    }

    @Test
    void localDevelopmentIsAllowed() throws Exception {
        mockMvc.perform(options("/api/apartments")
                        .header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"));
    }

    @Test
    void aPreflightFromAnotherOriginGetsNoAllowOrigin() throws Exception {
        mockMvc.perform(options("/api/apartments")
                        .header("Origin", EVIL)
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "authorization"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void anActualRequestFromAnotherOriginGetsNoAllowOrigin() throws Exception {
        mockMvc.perform(get("/api/apartments")
                        .header("Origin", EVIL)
                        .header("Authorization", bearer("owner")))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void anActualRequestFromTheAppsOwnOriginGetsAllowOrigin() throws Exception {
        mockMvc.perform(get("/api/apartments")
                        .header("Origin", OWN)
                        .header("Authorization", bearer("owner")))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", OWN));
    }

    @Test
    void aSameOriginRequestNeedsNoCorsEntry() throws Exception {
        // Behind nginx the browser calls the API on the page's own origin: no CORS check applies.
        mockMvc.perform(get("http://shop.example/api/apartments")
                        .header("Origin", "http://shop.example")
                        .header("Authorization", bearer("owner")))
                .andExpect(status().isOk());
    }
}
