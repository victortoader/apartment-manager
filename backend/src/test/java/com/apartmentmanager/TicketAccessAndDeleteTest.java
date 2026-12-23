package com.apartmentmanager;

import com.apartmentmanager.model.Apartment;
import com.apartmentmanager.model.Application;
import com.apartmentmanager.model.Inspection;
import com.apartmentmanager.model.Ticket;
import com.apartmentmanager.model.User;
import com.apartmentmanager.repository.ApplicationRepository;
import com.apartmentmanager.repository.InspectionRepository;
import com.apartmentmanager.repository.TicketRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A tenant who moved loses their old tickets; deleting an apartment removes its inspections and applications; marking read twice is fine. */
class TicketAccessAndDeleteTest extends AbstractIntegrationTest {

    @Autowired private TicketRepository ticketRepository;
    @Autowired private InspectionRepository inspectionRepository;
    @Autowired private ApplicationRepository applicationRepository;

    private Ticket ticketOfTenantIn(Apartment apartment) {
        User tenant = userRepository.findByUsername("tenant").orElseThrow();
        tenant.setApartment(apartment);
        userRepository.save(tenant);
        Ticket ticket = new Ticket("Leak", "Sink", apartment, tenant);
        ticket.getPhotoPaths().add("old-photo.png");
        return ticketRepository.save(ticket);
    }

    private void moveTenantTo(Apartment apartment) {
        User tenant = userRepository.findByUsername("tenant").orElseThrow();
        tenant.setApartment(apartment);
        userRepository.save(tenant);
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void aTenantReachesOwnTicketsOfTheAssignedApartment() throws Exception {
        Ticket ticket = ticketOfTenantIn(createApartment("Home"));
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(get("/api/tickets/" + ticket.getId()).header("Authorization", bearer("tenant")))
                .andExpect(status().isOk());
    }

    @Test
    void aTenantWhoMovedNoLongerReachesTicketsOfThePreviousApartment() throws Exception {
        Ticket ticket = ticketOfTenantIn(createApartment("Old Home"));
        moveTenantTo(createApartment("New Home"));

        mockMvc.perform(get("/api/tickets/" + ticket.getId()).header("Authorization", bearer("tenant")))
                .andExpect(status().isForbidden());
        mockMvc.perform(multipart("/api/tickets/" + ticket.getId() + "/photos")
                        .file(new MockMultipartFile("file", "p.png", "image/png", new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10}))
                        .header("Authorization", bearer("tenant")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/tickets/photos/old-photo.png").header("Authorization", bearer("tenant")))
                .andExpect(status().isForbidden());
    }

    @Test
    void markingATicketReadTwiceSucceeds() throws Exception {
        Ticket ticket = ticketOfTenantIn(createApartment("Read Apt"));
        entityManager.flush();
        entityManager.clear();

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/tickets/" + ticket.getId() + "/read").header("Authorization", bearer("owner")))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void deletingAnApartmentRemovesItsInspectionsAndApplications() throws Exception {
        Apartment apartment = createApartment("Doomed");
        Inspection inspection = new Inspection();
        inspection.setApartment(apartment);
        inspection.setCreatedAt(LocalDateTime.now());
        inspection.setUpdatedAt(LocalDateTime.now());
        inspectionRepository.save(inspection);
        applicationRepository.save(new Application(apartment, "Anna", "anna@example.com", null, "a.pdf", "a.pdf", null));
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(delete("/api/apartments/" + apartment.getId()).header("Authorization", bearer("owner")))
                .andExpect(status().is2xxSuccessful());

        assertThat(inspectionRepository.findByApartmentIdOrderByCreatedAtDesc(apartment.getId())).isEmpty();
        assertThat(applicationRepository.findByApartmentIdOrderBySubmittedAtDesc(apartment.getId())).isEmpty();
        assertThat(apartmentRepository.findById(apartment.getId())).isEmpty();
    }
}
