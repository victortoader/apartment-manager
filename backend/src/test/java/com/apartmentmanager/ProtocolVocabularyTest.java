package com.apartmentmanager;

import com.apartmentmanager.model.Apartment;
import com.apartmentmanager.knowledge.PdfLabels;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The words and constraints of the handover protocol, as generated from knowledge/ontology/protocol.ttl. */
class ProtocolVocabularyTest extends AbstractIntegrationTest {

    private static final String SECTIONS = "{\"documentType\": \"Uebergabeprotokoll\", \"sections\": "
            + "[{\"title\": \"Hall\", \"rows\": [{\"detail\": \"Floor\", \"status\": \"%s\"}]}]}";

    private org.springframework.test.web.servlet.ResultActions create(Apartment apartment, String rowStatus) throws Exception {
        return mockMvc.perform(post("/api/apartments/" + apartment.getId() + "/inspections")
                .header("Authorization", bearer("owner"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(SECTIONS.formatted(rowStatus)));
    }

    @Test
    void germanFallbackIsTheWordingTheAppPrints() {
        PdfLabels labels = new PdfLabels(null);
        assertThat(labels.get("missing")).isEqualTo("Fehlt");
        assertThat(labels.get("photoIndex")).isEqualTo("Bildverzeichnis");
        assertThat(labels.get("photos")).isEqualTo("Bilder");
        assertThat(labels.get("cityPrefix")).isEqualTo("Ort:");
        assertThat(PdfLabels.isValidLabelKey("signatures")).isTrue();
        assertThat(PdfLabels.isValidLabelKey("nonsense")).isFalse();
    }

    @Test
    void knownAndEmptyRowStatusesAreStored() throws Exception {
        Apartment apartment = createApartment("Status Apt");
        for (String rowStatus : new String[]{"new", "normal", "defect", "missing", ""}) {
            create(apartment, rowStatus).andExpect(status().isOk());
        }
    }

    @Test
    void anUnknownRowStatusIsRefusedAndNothingIsStored() throws Exception {
        Apartment apartment = createApartment("Bad Status Apt");

        create(apartment, "broken").andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("Unknown row status"));

        mockMvc.perform(get("/api/apartments/" + apartment.getId() + "/inspections").header("Authorization", bearer("owner")))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void anUpdateWithAnUnknownRowStatusIsRefused() throws Exception {
        Apartment apartment = createApartment("Update Status Apt");
        String saved = create(apartment, "normal").andReturn().getResponse().getContentAsString();
        long id = objectMapper.readTree(saved).get("id").asLong();

        mockMvc.perform(put("/api/inspections/" + id)
                        .header("Authorization", bearer("owner"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SECTIONS.formatted("broken")))
                .andExpect(status().isBadRequest());
    }
}
