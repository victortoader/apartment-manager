package com.apartmentmanager.controller;

import com.apartmentmanager.model.Apartment;
import com.apartmentmanager.model.Application;
import com.apartmentmanager.repository.ApplicationRepository;
import com.apartmentmanager.service.ApartmentService;
import com.apartmentmanager.service.PhotoStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/applications")
@RequiredArgsConstructor
public class ApplicationController {

    /** A plausible e-mail address: something@domain.tld, no spaces. */
    private static final java.util.regex.Pattern EMAIL = java.util.regex.Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    /** The most applicant documents one application may carry; the endpoint is public. */
    static final int MAX_FILES = 5;

    private final ApplicationRepository applicationRepository;
    private final ApartmentService apartmentService;
    private final PhotoStorageService photoStorageService;

    @PostMapping
    public ResponseEntity<Map<String, Object>> submit(
            @RequestParam("apartmentId") Long apartmentId,
            @RequestParam("applicantName") String applicantName,
            @RequestParam("applicantEmail") String applicantEmail,
            @RequestParam(value = "applicantPhone", required = false) String applicantPhone,
            @RequestParam(value = "formData", required = false) String formData,
            @RequestParam("files") MultipartFile[] files) {
        // The endpoint is public: check everything before anything is stored.
        String name = applicantName.trim();
        String email = applicantEmail.trim();
        if (name.isEmpty()) {
            return refused("A name is required");
        }
        if (!EMAIL.matcher(email).matches()) {
            return refused("A valid email address is required");
        }
        if (files.length == 0 || java.util.Arrays.stream(files).anyMatch(MultipartFile::isEmpty)) {
            return refused("At least one file is required, and no file may be empty");
        }
        if (files.length > MAX_FILES) {
            return refused("At most " + MAX_FILES + " files are allowed");
        }
        // The type comes from the content, and so does the stored extension, which decides how the file is served.
        String[] extensions = new String[files.length];
        for (int i = 0; i < files.length; i++) {
            extensions[i] = PhotoStorageService.documentExtension(files[i]);
            if (extensions[i] == null) {
                return refused("Only PDF, JPEG or PNG files are allowed");
            }
        }
        Apartment apartment = apartmentService.findById(apartmentId);
        List<String> storedNames = new java.util.ArrayList<>();
        try {
            String[] originalNames = new String[files.length];
            for (int i = 0; i < files.length; i++) {
                storedNames.add(photoStorageService.store(files[i], extensions[i]));
                originalNames[i] = files[i].getOriginalFilename();
            }
            Application application = new Application(apartment, name, email,
                    applicantPhone, String.join(", ", storedNames), String.join(", ", originalNames), formData);
            applicationRepository.save(application);
            return ResponseEntity.ok(Map.of("success", true, "id", application.getId()));
        } catch (IOException e) {
            deleteQuietly(storedNames);
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "File upload failed"));
        } catch (RuntimeException e) {
            deleteQuietly(storedNames);
            throw e;
        }
    }

    /** Removes the files a failed upload already stored, so they don't stay behind without an application. */
    private void deleteQuietly(List<String> storedNames) {
        for (String storedName : storedNames) {
            try {
                photoStorageService.delete(storedName);
            } catch (RuntimeException ignored) {
                // best effort: the upload already failed, report that failure
            }
        }
    }

    private static ResponseEntity<Map<String, Object>> refused(String message) {
        return ResponseEntity.badRequest().body(Map.of("success", false, "error", message));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<List<Application>> getByApartment(@RequestParam("apartmentId") Long apartmentId) {
        return ResponseEntity.ok(applicationRepository.findByApartmentIdOrderBySubmittedAtDesc(apartmentId));
    }

    @GetMapping("/counts")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<Map<Long, Integer>> getCounts() {
        List<Application> all = applicationRepository.findAll();
        Map<Long, Integer> counts = new java.util.HashMap<>();
        for (Application app : all) {
            Long aptId = app.getApartment().getId();
            counts.put(aptId, counts.getOrDefault(aptId, 0) + 1);
        }
        return ResponseEntity.ok(counts);
    }

    @GetMapping("/files/{fileName}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<Resource> getFile(@PathVariable String fileName) {
        if (!isApplicantDocument(fileName)) {
            return ResponseEntity.notFound().build();
        }
        try {
            Path filePath = photoStorageService.load(fileName);
            Resource resource = new UrlResource(filePath.toUri());
            if (resource.exists()) {
                String contentType = "application/octet-stream";
                if (fileName.endsWith(".pdf")) contentType = "application/pdf";
                else if (fileName.endsWith(".jpg") || fileName.endsWith(".jpeg")) contentType = "image/jpeg";
                else if (fileName.endsWith(".png")) contentType = "image/png";
                else if (fileName.endsWith(".doc") || fileName.endsWith(".docx")) contentType = "application/msword";
                return ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(contentType))
                        .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                        .body(resource);
            }
            return ResponseEntity.notFound().build();
        } catch (Exception e) {
            return ResponseEntity.notFound().build();
        }
    }

    /** Applications store their documents as one ", "-joined list of stored file names. */
    private boolean isApplicantDocument(String fileName) {
        return applicationRepository.findByStoredFileNameContaining(fileName).stream()
                .flatMap(app -> java.util.Arrays.stream(app.getStoredFileName().split(",\\s*")))
                .anyMatch(fileName::equals);
    }
}
