package com.apartmentmanager;

import com.apartmentmanager.model.Apartment;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The required fields of contacts and notes (knowledge/ontology/shapes.ttl). */
class ContactNoteConstraintsTest extends AbstractIntegrationTest {

    private ResultActions send(String path, String json) throws Exception {
        return mockMvc.perform(post(path)
                .header("Authorization", bearer("owner"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    @Test
    void blankOrMissingFieldsAreRefusedAndNothingIsStored() throws Exception {
        Apartment apartment = createApartment("Contact Apt");
        String contacts = "/api/apartments/" + apartment.getId() + "/contacts";
        String notes = "/api/apartments/" + apartment.getId() + "/notes";

        for (String json : List.of("{}", "{\"name\": \" \", \"value\": \"1\"}", "{\"name\": \"n\", \"value\": \"\"}")) {
            send(contacts, json).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("Name and value are required"));
        }
        for (String json : List.of("{}", "{\"content\": \"  \"}")) {
            send(notes, json).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("Content is required"));
        }

        for (String list : List.of(contacts, notes)) {
            mockMvc.perform(get(list).header("Authorization", bearer("owner"))).andExpect(jsonPath("$.length()").value(0));
        }
    }

    @Test
    void completeOnesAreStored() throws Exception {
        Apartment apartment = createApartment("Complete Apt");

        send("/api/apartments/" + apartment.getId() + "/contacts", "{\"name\": \"n\", \"value\": \"v\"}").andExpect(status().isOk());
        send("/api/apartments/" + apartment.getId() + "/notes", "{\"content\": \"c\"}").andExpect(status().isOk());
    }
}
