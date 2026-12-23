package com.apartmentmanager;

import com.apartmentmanager.model.Apartment;
import com.apartmentmanager.model.Role;
import com.apartmentmanager.model.User;
import com.apartmentmanager.knowledge.Vocabulary;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Roles and what a person may send for a user (knowledge/ontology). */
class UserVocabularyTest extends AbstractIntegrationTest {

    @Test
    void theEnumAndTheOntologyNameTheSameRoles() {
        assertThat(Vocabulary.get().allowed("userRole"))
                .containsExactlyElementsOf(Arrays.stream(Role.values()).map(Enum::name).toList());
        assertThat(Arrays.stream(Role.values()).filter(role -> Vocabulary.get().mayHaveApartment(role.name())))
                .containsExactly(Role.TENANT);
    }

    @Test
    void aUserWithoutNameOrPasswordOrKnownRoleIsNotCreated() throws Exception {
        long before = userRepository.count();
        for (String json : List.of(
                "{\"username\": \" \", \"password\": \"x\", \"role\": \"TENANT\"}",
                "{\"username\": \"new1\", \"password\": \"\", \"role\": \"TENANT\"}",
                "{\"username\": \"new2\", \"role\": \"TENANT\"}",
                "{\"username\": \"new3\", \"password\": \"x\", \"role\": \"GUEST\"}",
                "{\"username\": \"new4\", \"password\": \"x\"}")) {
            mockMvc.perform(post("/api/users")
                            .header("Authorization", bearer("owner"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").isNotEmpty());
        }
        assertThat(userRepository.count()).isEqualTo(before);
    }

    @Test
    void onlyATenantCanBeAssignedAnApartment() throws Exception {
        Apartment apartment = createApartment("Assign Apt");
        for (String username : List.of("owner", "admin")) {
            User user = userRepository.findByUsername(username).orElseThrow();

            mockMvc.perform(put("/api/users/" + user.getId() + "/apartment")
                            .header("Authorization", bearer("owner"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"apartmentId\": " + apartment.getId() + "}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("Only a tenant can be assigned an apartment"));

            assertThat(userRepository.findByUsername(username).orElseThrow().getApartment()).isNull();
        }
    }
}
