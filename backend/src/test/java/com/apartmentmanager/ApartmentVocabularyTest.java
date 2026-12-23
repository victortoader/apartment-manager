package com.apartmentmanager;

import com.apartmentmanager.model.Apartment;
import com.apartmentmanager.model.ApartmentStatus;
import com.apartmentmanager.model.DocumentType;
import com.apartmentmanager.knowledge.Vocabulary;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The words and constraints of apartments and apartment documents (knowledge/ontology). */
class ApartmentVocabularyTest extends AbstractIntegrationTest {

    private ResultActions details(Apartment apartment, String json) throws Exception {
        return mockMvc.perform(put("/api/apartments/" + apartment.getId() + "/details")
                .header("Authorization", bearer("owner"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    @Test
    void theEnumsAndTheOntologyNameTheSameValues() {
        assertThat(Vocabulary.get().allowed("apartmentStatus"))
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(ApartmentStatus.values()).map(Enum::name).toList());
        assertThat(Vocabulary.get().allowed("documentKind"))
                .containsExactlyElementsOf(Arrays.stream(DocumentType.values()).map(Enum::name).toList());
    }

    @Test
    void refusedDetailsChangeNothing() throws Exception {
        Apartment apartment = createApartment("Details Apt");

        for (String json : List.of(
                "{\"price\": -1, \"description\": \"changed\"}",
                "{\"price\": \"abc\"}",
                "{\"price\": \"NaN\"}",
                "{\"status\": \"SOLD\"}",
                "{\"status\": \"AVAILABLE_FROM\"}",
                "{\"status\": \"AVAILABLE_FROM\", \"availableFrom\": \"tomorrow\"}")) {
            details(apartment, json).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").isNotEmpty());
        }

        Apartment stored = apartmentRepository.findById(apartment.getId()).orElseThrow();
        assertThat(stored.getPrice()).isEqualTo(1000.0);
        assertThat(stored.getDescription()).isEqualTo("Desc");
    }

    @Test
    void allowedDetailsAreStored() throws Exception {
        Apartment apartment = createApartment("Allowed Apt");

        details(apartment, "{\"price\": 0, \"status\": \"AVAILABLE_FROM\", \"availableFrom\": \"2027-01-01\"}").andExpect(status().isOk());
        details(apartment, "{\"price\": null, \"status\": \"RENTED\", \"availableFrom\": \"\"}").andExpect(status().isOk());
    }

    @Test
    void anApartmentWithNegativeNumbersIsNotCreated() throws Exception {
        long before = apartmentRepository.count();
        for (String field : List.of("price", "rooms", "area")) {
            mockMvc.perform(post("/api/apartments")
                            .header("Authorization", bearer("owner"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\": \"T\", \"" + field + "\": -1}"))
                    .andExpect(status().isBadRequest());
        }
        assertThat(apartmentRepository.count()).isEqualTo(before);
    }

    @Test
    void anApartmentDocumentOfAnotherFileTypeIsRefused() throws Exception {
        Apartment apartment = createApartment("Docs Apt");
        for (String name : List.of("script.html", "noextension")) {
            mockMvc.perform(multipart("/api/apartments/" + apartment.getId() + "/protocols")
                            .file(new MockMultipartFile("file", name, "text/html", "x".getBytes()))
                            .param("documentType", "OTHER")
                            .header("Authorization", bearer("owner")))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(get("/api/apartments/" + apartment.getId() + "/protocols").header("Authorization", bearer("owner")))
                .andExpect(jsonPath("$.length()").value(0));
    }
}
