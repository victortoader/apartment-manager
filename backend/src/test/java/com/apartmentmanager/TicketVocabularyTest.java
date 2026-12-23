package com.apartmentmanager;

import com.apartmentmanager.model.Apartment;
import com.apartmentmanager.model.Ticket;
import com.apartmentmanager.model.TicketStatus;
import com.apartmentmanager.model.User;
import com.apartmentmanager.repository.TicketRepository;
import com.apartmentmanager.knowledge.Vocabulary;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The statuses, constraints and photo limit of tickets (knowledge/ontology). */
class TicketVocabularyTest extends AbstractIntegrationTest {

    @Autowired private TicketRepository ticketRepository;

    private Ticket ticketOfTenant(int photos) {
        Apartment apartment = createApartment("Ticket Apt");
        User tenant = userRepository.findByUsername("tenant").orElseThrow();
        tenant.setApartment(apartment);
        userRepository.save(tenant);
        Ticket ticket = new Ticket("Leak", "Sink", apartment, tenant);
        for (int i = 0; i < photos; i++) ticket.getPhotoPaths().add("photo" + i + ".png");
        ticket = ticketRepository.save(ticket);
        entityManager.flush();
        entityManager.clear();
        return ticket;
    }

    private ResultActions addPhoto(Ticket ticket, String user) throws Exception {
        return mockMvc.perform(multipart("/api/tickets/" + ticket.getId() + "/photos")
                .file(new MockMultipartFile("file", "p.png", "image/png", new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10}))
                .header("Authorization", bearer(user)));
    }

    @Test
    void theEnumAndTheOntologyNameTheSameStatuses() {
        assertThat(Vocabulary.get().allowed("ticketStatus"))
                .containsExactlyElementsOf(Arrays.stream(TicketStatus.values()).map(Enum::name).toList());
        assertThat(Vocabulary.get().isRequired("ticketTitle")).isTrue();
    }

    @Test
    void anUnknownOrMissingStatusIsRefusedAndTheTicketKeepsItsStatus() throws Exception {
        Ticket ticket = ticketOfTenant(0);

        for (String json : List.of("{\"status\": \"RESOLVED\"}", "{}")) {
            mockMvc.perform(patch("/api/tickets/" + ticket.getId())
                            .header("Authorization", bearer("owner"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json))
                    .andExpect(status().isBadRequest());
        }

        assertThat(ticketRepository.findById(ticket.getId()).orElseThrow().getStatus()).isEqualTo(TicketStatus.NEW);
    }

    @Test
    void aTicketPhotoMustBeAnImage() throws Exception {
        Ticket ticket = ticketOfTenant(0);

        mockMvc.perform(multipart("/api/tickets/" + ticket.getId() + "/photos")
                        .file(new MockMultipartFile("file", "page.png", "image/png", "<html>".getBytes()))
                        .header("Authorization", bearer("tenant")))
                .andExpect(status().isBadRequest());

        assertThat(ticketRepository.findById(ticket.getId()).orElseThrow().getPhotoPaths()).isEmpty();
    }

    @Test
    void aTenantIsHeldToThePhotoLimitAndTheOwnerIsNot() throws Exception {
        assertThat(Vocabulary.get().ticketPhotoLimit()).isEqualTo(5);
        Ticket full = ticketOfTenant(5);

        addPhoto(full, "tenant").andExpect(status().isBadRequest());
        addPhoto(full, "owner").andExpect(status().isOk());
    }
}
