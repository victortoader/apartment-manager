package com.apartmentmanager;

import com.apartmentmanager.model.Apartment;
import com.apartmentmanager.model.Application;
import com.apartmentmanager.repository.ApplicationRepository;
import com.apartmentmanager.service.PhotoStorageService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What the public application endpoint accepts: a name, a plausible e-mail address and
 * one to five non-empty PDF, JPEG or PNG files, recognised by their first bytes.
 */
class ApplicationInputTest extends AbstractIntegrationTest {

    private static final byte[] PDF = "%PDF-1.4\n".getBytes();
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10, 'J', 'F', 'I', 'F'};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    @Autowired private ApplicationRepository applicationRepository;
    @MockitoSpyBean private PhotoStorageService photoStorageService;

    private ResultActions submit(Apartment apartment, String name, String email, byte[] file) throws Exception {
        return submit(apartment, name, email, new MockMultipartFile("files", "a.pdf", "application/pdf", file));
    }

    private ResultActions submit(Apartment apartment, String name, String email, MockMultipartFile... files) throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/applications");
        for (MockMultipartFile file : files) {
            request.file(file);
        }
        return mockMvc.perform(request
                .param("apartmentId", apartment.getId().toString())
                .param("applicantName", name)
                .param("applicantEmail", email));
    }

    private ResultActions submit(Apartment apartment, MockMultipartFile... files) throws Exception {
        return submit(apartment, "Anna", "anna@example.com", files);
    }

    private static MockMultipartFile file(String name, byte[] content) {
        return new MockMultipartFile("files", name, "application/octet-stream", content);
    }

    private static Set<String> storedFiles() throws IOException {
        if (!Files.isDirectory(tempDir)) {
            return Set.of();
        }
        try (Stream<Path> files = Files.list(tempDir)) {
            return files.map(p -> p.getFileName().toString()).collect(Collectors.toSet());
        }
    }

    private List<Application> storedFor(Apartment apartment) {
        return applicationRepository.findByApartmentIdOrderBySubmittedAtDesc(apartment.getId());
    }

    @Test
    void anythingButAPdfOrImageByContentIsRefused() throws Exception {
        Apartment apartment = createApartment("Type Apt");
        Set<String> before = storedFiles();

        for (MockMultipartFile refused : List.of(
                file("page.html", "<html><script>alert(1)</script></html>".getBytes()),
                file("a.pdf", "<html>".getBytes()),
                file("photo.jpg", "MZ executable".getBytes()))) {
            submit(apartment, refused)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("Only PDF, JPEG or PNG files are allowed"));
        }

        assertThat(storedFor(apartment)).isEmpty();
        assertThat(storedFiles()).isEqualTo(before);
    }

    @Test
    void aPdfAndAJpegAreAcceptedAndStoredWithTheDetectedExtension() throws Exception {
        Apartment apartment = createApartment("Accept Apt");

        submit(apartment, file("scan.PDF", PDF), file("passport.jpeg", JPEG), file("payslip.png", PNG))
                .andExpect(status().isOk());

        Application application = storedFor(apartment).getFirst();
        List<String> names = List.of(application.getStoredFileName().split(",\\s*"));
        assertThat(names).hasSize(3);
        assertThat(names.get(0)).endsWith(".pdf");
        assertThat(names.get(1)).endsWith(".jpg");
        assertThat(names.get(2)).endsWith(".png");
        assertThat(storedFiles()).containsAll(names);
        assertThat(application.getOriginalFileName()).isEqualTo("scan.PDF, passport.jpeg, payslip.png");
    }

    @Test
    void theStoredExtensionComesFromTheContentNotTheFileName() throws Exception {
        Apartment apartment = createApartment("Ext Apt");

        submit(apartment, file("invoice.html", PDF)).andExpect(status().isOk());

        assertThat(storedFor(apartment).getFirst().getStoredFileName()).endsWith(".pdf").doesNotContain(".html");
    }

    @Test
    void moreThanFiveFilesAreRefused() throws Exception {
        Apartment apartment = createApartment("Many Apt");
        Set<String> before = storedFiles();
        MockMultipartFile[] six = Stream.generate(() -> file("a.pdf", PDF)).limit(6).toArray(MockMultipartFile[]::new);

        submit(apartment, six)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("At most 5 files are allowed"));

        assertThat(storedFor(apartment)).isEmpty();
        assertThat(storedFiles()).isEqualTo(before);
    }

    @Test
    void fiveFilesAreAccepted() throws Exception {
        Apartment apartment = createApartment("Five Apt");
        MockMultipartFile[] five = Stream.generate(() -> file("a.pdf", PDF)).limit(5).toArray(MockMultipartFile[]::new);

        submit(apartment, five).andExpect(status().isOk());

        assertThat(storedFor(apartment)).hasSize(1);
    }

    @Test
    void aFailedUploadLeavesNoFilesBehind() throws Exception {
        Apartment apartment = createApartment("Fail Apt");
        Set<String> before = storedFiles();
        // The first file is stored, the second fails (a full disk, for example).
        doCallRealMethod()
                .doThrow(new IOException("disk full"))
                .when(photoStorageService).store(any(), anyString());
        try {
            submit(apartment, file("a.pdf", PDF), file("b.pdf", PDF))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("File upload failed"));
        } finally {
            reset(photoStorageService);
        }

        assertThat(storedFor(apartment)).isEmpty();
        assertThat(storedFiles()).isEqualTo(before);
    }

    @Test
    void aCompleteApplicationIsStoredTrimmed() throws Exception {
        Apartment apartment = createApartment("Apply Apt");

        submit(apartment, "  Anna Muster ", " anna@example.com ", PDF).andExpect(status().isOk());

        assertThat(storedFor(apartment)).singleElement().satisfies(application -> {
            assertThat(application.getApplicantName()).isEqualTo("Anna Muster");
            assertThat(application.getApplicantEmail()).isEqualTo("anna@example.com");
        });
    }

    @Test
    void anIncompleteApplicationIsRefusedAndNotStored() throws Exception {
        Apartment apartment = createApartment("Refuse Apt");

        for (ResultActions result : List.of(
                submit(apartment, "   ", "anna@example.com", PDF),
                submit(apartment, "Anna", "", PDF),
                submit(apartment, "Anna", "anna", PDF),
                submit(apartment, "Anna", "anna@example", PDF),
                submit(apartment, "Anna", "an na@example.com", PDF),
                submit(apartment, "Anna", "anna@example.com", new byte[0]))) {
            result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false));
        }

        assertThat(storedFor(apartment)).isEmpty();
    }
}
