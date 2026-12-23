package com.apartmentmanager;

import com.apartmentmanager.model.Apartment;
import com.apartmentmanager.model.Application;
import com.apartmentmanager.repository.ApplicationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What the public application endpoint accepts : a name, a plausible e-mail address and non-empty PDF files. */
class ApplicationInputTest extends AbstractIntegrationTest {

    @Autowired private ApplicationRepository applicationRepository;

    private ResultActions submit(Apartment apartment, String name, String email, byte[] file) throws Exception {
        return mockMvc.perform(multipart("/api/applications")
                .file(new MockMultipartFile("files", "a.pdf", "application/pdf", file))
                .param("apartmentId", apartment.getId().toString())
                .param("applicantName", name)
                .param("applicantEmail", email));
    }

    @Test
    void onlyAPdfByNameAndContentIsAccepted() throws Exception {
        Apartment apartment = createApartment("Pdf Apt");
        for (String[] file : new String[][]{{"a.html", "%PDF"}, {"a.pdf", "<html>"}, {"noextension", "%PDF"}}) {
            mockMvc.perform(multipart("/api/applications")
                            .file(new MockMultipartFile("files", file[0], "application/pdf", file[1].getBytes()))
                            .param("apartmentId", apartment.getId().toString())
                            .param("applicantName", "Anna")
                            .param("applicantEmail", "anna@example.com"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("Only PDF files are allowed"));
        }
        assertThat(storedFor(apartment)).isEmpty();
    }

    private List<Application> storedFor(Apartment apartment) {
        return applicationRepository.findByApartmentIdOrderBySubmittedAtDesc(apartment.getId());
    }

    @Test
    void aCompleteApplicationIsStoredTrimmed() throws Exception {
        Apartment apartment = createApartment("Apply Apt");

        submit(apartment, "  Anna Muster ", " anna@example.com ", "%PDF".getBytes()).andExpect(status().isOk());

        assertThat(storedFor(apartment)).singleElement().satisfies(application -> {
            assertThat(application.getApplicantName()).isEqualTo("Anna Muster");
            assertThat(application.getApplicantEmail()).isEqualTo("anna@example.com");
        });
    }

    @Test
    void anIncompleteApplicationIsRefusedAndNotStored() throws Exception {
        Apartment apartment = createApartment("Refuse Apt");
        byte[] pdf = "%PDF".getBytes();

        for (ResultActions result : List.of(
                submit(apartment, "   ", "anna@example.com", pdf),
                submit(apartment, "Anna", "", pdf),
                submit(apartment, "Anna", "anna", pdf),
                submit(apartment, "Anna", "anna@example", pdf),
                submit(apartment, "Anna", "an na@example.com", pdf),
                submit(apartment, "Anna", "anna@example.com", new byte[0]))) {
            result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false));
        }

        assertThat(storedFor(apartment)).isEmpty();
    }
}
