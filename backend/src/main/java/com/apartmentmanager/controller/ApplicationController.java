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
        if (!java.util.Arrays.stream(files).allMatch(ApplicationController::isPdf)) {
            return refused("Only PDF files are allowed");
        }
        try {
            Apartment apartment = apartmentService.findById(apartmentId);
            String[] storedNames = new String[files.length];
            String[] originalNames = new String[files.length];
            for (int i = 0; i < files.length; i++) {
                storedNames[i] = photoStorageService.store(files[i]);
                originalNames[i] = files[i].getOriginalFilename();
            }
            Application application = new Application(apartment, name, email,
                    applicantPhone, String.join(", ", storedNames), String.join(", ", originalNames), formData);
            applicationRepository.save(application);
            return ResponseEntity.ok(Map.of("success", true, "id", application.getId()));
        } catch (IOException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "File upload failed"));
        }
    }

    /** Both the name and the content must say PDF: the name decides how the file is served later. */
    private static boolean isPdf(MultipartFile file) {
        String name = file.getOriginalFilename();
        int dot = name == null ? -1 : name.lastIndexOf('.');
        if (dot < 0 || !"pdf".equals(name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT))) {
            return false;
        }
        try (var in = file.getInputStream()) {
            return "%PDF".equals(new String(in.readNBytes(4), java.nio.charset.StandardCharsets.US_ASCII));
        } catch (IOException e) {
            return false;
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
