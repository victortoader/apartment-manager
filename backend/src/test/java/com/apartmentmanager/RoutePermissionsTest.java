package com.apartmentmanager;

import com.apartmentmanager.model.*;
import com.apartmentmanager.repository.*;
import com.apartmentmanager.service.BillExtractionService;
import com.apartmentmanager.service.BillPaymentService;
import com.apartmentmanager.service.PhotoStorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * The permission table of the ontology (knowledge/ontology/permissions.ttl) against the running backend: every route
 * is listed, and each kind of person gets what the table says. The table only describes; Spring enforces.
 */
class RoutePermissionsTest extends AbstractIntegrationTest {

    /** otherTenant is assigned another apartment and created none of the tickets. */
    private static final List<String> ACTORS = List.of("anonymous", "owner", "admin", "tenant", "otherTenant");

    @Autowired @Qualifier("requestMappingHandlerMapping") private RequestMappingHandlerMapping mappings;
    @Autowired private BillPaymentRepository bills;
    @Autowired private BillPaymentService billPaymentService;
    @Autowired private TicketRepository tickets;
    @Autowired private ContactRepository contacts;
    @Autowired private NoteRepository notes;
    @Autowired private InspectionRepository inspections;
    @Autowired private InspectionSectionRepository sections;
    @Autowired private InspectionRowRepository rows;
    @Autowired private InspectionRowPhotoRepository rowPhotos;
    @Autowired private ApplicationRepository applications;
    @Autowired private PhotoStorageService storage;
    @Autowired private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    @MockitoBean private BillExtractionService extraction;

    private Apartment apartment;
    private Apartment emptyApartment;
    private User spareUser;
    private BillPayment bill;
    private Ticket ticket;
    private Contact contact;
    private Note note;
    private HandoverProtocol document;
    private Inspection inspection;
    private InspectionSection section;
    private InspectionRow row;
    private InspectionRowPhoto rowPhoto;
    private String apartmentPhoto;
    private String ticketPhoto;
    private String applicationFile;

    private static List<JsonNode> table() throws IOException {
        JsonNode root = new ObjectMapper().readTree(Files.readString(Path.of("../knowledge/generated/permissions.json")));
        List<JsonNode> routes = new ArrayList<>();
        root.get("routes").forEach(routes::add);
        return routes;
    }

    static Stream<Arguments> calls() throws IOException {
        return table().stream().flatMap(route -> ACTORS.stream().map(actor -> Arguments.of(
                route.get("method").asString(), route.get("path").asString(),
                route.get("access").asString(), route.get("refusal").asString(), actor)));
    }

    private static String normalised(String method, String path) {
        return method + " " + path.replaceAll("\\{[^}]*}", "{}");
    }

    @Test
    void theTableListsExactlyTheRoutesOfTheBackend() throws IOException {
        Set<String> actual = mappings.getHandlerMethods().keySet().stream()
                .flatMap(info -> info.getPatternValues().stream()
                        .filter(path -> path.startsWith("/api/"))
                        .flatMap(path -> info.getMethodsCondition().getMethods().stream().map(m -> normalised(m.name(), path))))
                .collect(Collectors.toSet());

        Set<String> listed = table().stream()
                .map(route -> normalised(route.get("method").asString(), route.get("path").asString()))
                .collect(Collectors.toSet());

        assertThat(listed).containsExactlyInAnyOrderElementsOf(actual);
    }

    @ParameterizedTest(name = "{4}: {0} {1} [{2}]")
    @MethodSource("calls")
    void eachPersonGetsWhatTheTableSays(String method, String path, String access, String refusal, String actor) throws Exception {
        createRecords();
        when(extraction.analyze(any(Path.class), any()))
                .thenReturn(new BillExtractionService.ExtractionResult("bill", "Other Payments", 1.0, "EUR", 0.9));

        AbstractMockHttpServletRequestBuilder<?> call = call(method, path);
        if (!actor.equals("anonymous")) call.header("Authorization", bearer(actor));
        MockHttpServletResponse response = mockMvc.perform(call).andReturn().getResponse();

        boolean allowed = switch (access) {
            case "public" -> true;
            case "anyUser" -> !actor.equals("anonymous");
            case "staff" -> actor.equals("owner") || actor.equals("admin");
            case "owner" -> actor.equals("owner");
            case "assignedApartment", "ownTicket" -> !actor.equals("anonymous") && !actor.equals("otherTenant");
            default -> throw new IllegalStateException("unknown access " + access);
        };
        String got = response.getStatus() + " " + response.getContentAsString();
        if (allowed) {
            assertThat(response.getStatus()).as(got).isBetween(200, 299);
            if (refusal.equals("emptyList")) assertThat(response.getContentAsString()).as(got).isNotEqualTo("[]");
        } else if (actor.equals("otherTenant") && refusal.equals("emptyList")) {
            assertThat(response.getStatus()).as(got).isEqualTo(200);
            assertThat(response.getContentAsString()).as(got).isEqualTo("[]");
        } else {
            // only the tenant refusal of an apartment-scoped route may differ from 403
            int expected = actor.equals("otherTenant") && refusal.equals("500") ? 500 : 403;
            assertThat(response.getStatus()).as(got).isEqualTo(expected);
        }
    }

    @Test
    void aTenantWhoMovedNoLongerReachesTicketsOfThePreviousApartment() throws Exception {
        createRecords();
        User tenant = userRepository.findByUsername("tenant").orElseThrow();
        tenant.setApartment(emptyApartment);
        userRepository.save(tenant);
        entityManager.flush();
        entityManager.clear();

        for (String[] route : new String[][]{{"GET", "/api/tickets/{id}"}, {"POST", "/api/tickets/{id}/photos"},
                {"GET", "/api/tickets/photos/{fileName}"}}) {
            AbstractMockHttpServletRequestBuilder<?> call = call(route[0], route[1]);
            call.header("Authorization", bearer("tenant"));
            assertThat(mockMvc.perform(call).andReturn().getResponse().getStatus()).as(route[0] + " " + route[1]).isEqualTo(403);
        }
    }

    @Test
    void deletingAnApartmentRemovesItsInspectionsAndApplications() throws Exception {
        createRecords();
        Ticket read = tickets.findById(ticket.getId()).orElseThrow();
        read.getReadBy().add(userRepository.findByUsername("owner").orElseThrow());
        tickets.save(read);
        entityManager.flush();
        entityManager.clear();

        for (Apartment target : List.of(apartment, emptyApartment)) { // inspections on one, an application on the other
            var delete = request(HttpMethod.DELETE, "/api/apartments/" + target.getId());
            delete.header("Authorization", bearer("owner"));
            assertThat(mockMvc.perform(delete).andReturn().getResponse().getStatus()).isEqualTo(204);
            entityManager.flush();
            entityManager.clear();
        }

        assertThat(inspections.findById(inspection.getId())).isEmpty();
        assertThat(sections.findById(section.getId())).isEmpty();
        assertThat(rows.findById(row.getId())).isEmpty();
        assertThat(rowPhotos.findById(rowPhoto.getId())).isEmpty();
        assertThat(applications.findByApartmentIdOrderBySubmittedAtDesc(emptyApartment.getId())).isEmpty();
        assertThat(apartmentRepository.findById(apartment.getId())).isEmpty();
    }

    // ---- one record of everything, in the tenant's apartment ------------------------------------------------

    private static byte[] png() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    private String stored(String name, String type) throws IOException {
        return storage.store(new MockMultipartFile("file", name, type, png()));
    }

    private void createRecords() throws Exception {
        apartment = createApartment("Permission Apt");
        emptyApartment = createApartment("Other Apt");

        User tenant = userRepository.findByUsername("tenant").orElseThrow();
        tenant.setApartment(apartment);
        userRepository.save(tenant);
        User other = new User("otherTenant", passwordEncoder.encode(TEST_PASSWORD), Role.TENANT, "o@example.com");
        other.setApartment(emptyApartment);
        userRepository.save(other);
        spareUser = userRepository.save(new User("spare", "irrelevant", Role.TENANT, "s@example.com"));

        apartmentPhoto = stored("a.png", "image/png");
        apartment.getPhotoPaths().add(apartmentPhoto);
        apartmentRepository.save(apartment);

        Path billFolder = (Path) ReflectionTestUtils.getField(billPaymentService, "uploadPath");
        Files.write(billFolder.resolve("permission-bill.pdf"), "%PDF-1.4".getBytes());
        bill = bills.save(new BillPayment("b.pdf", "permission-bill.pdf", "application/pdf", "Other Payments", "bill", apartment, tenant));

        ticket = new Ticket("Leak", "Sink", apartment, tenant);
        ticketPhoto = stored("t.png", "image/png");
        ticket.getPhotoPaths().add(ticketPhoto);
        ticket = tickets.save(ticket);

        contact = contacts.save(new Contact("Caretaker", "123", apartment));
        note = notes.save(new Note("Note", apartment));
        document = protocolRepository.save(new HandoverProtocol(stored("d.pdf", "application/pdf"), "d.pdf",
                "application/pdf", DocumentType.OTHER, apartment));

        inspection = new Inspection();
        inspection.setApartment(apartment);
        inspection.setSignaturesJson(jsonResource("inspections/signatures.json").replace("\\\"", "\""));
        inspection = inspections.save(inspection);
        section = new InspectionSection();
        section.setTitle("Hall");
        section.setInspection(inspection);
        section = sections.save(section);
        row = new InspectionRow();
        row.setSection(section);
        row = rows.save(row);
        rowPhoto = new InspectionRowPhoto();
        rowPhoto.setRow(row);
        rowPhoto.setStoredFileName(stored("r.png", "image/png"));
        rowPhoto.setOriginalFileName("r.png");
        rowPhoto = rowPhotos.save(rowPhoto);

        applicationFile = stored("application.pdf", "application/pdf");
        applications.save(new Application(emptyApartment, "Anna", "anna@example.com", "", applicationFile, "application.pdf", "{}"));

        entityManager.flush();
        entityManager.clear();
    }

    // ---- a valid request for each route ---------------------------------------------------------------------

    private AbstractMockHttpServletRequestBuilder<?> call(String method, String path) throws Exception {
        String url = path;
        if (path.startsWith("/api/apartments/protocols/")) {
            url = path.replace("{fileName}", document.getFileName()).replace("{id}", document.getId().toString());
        } else if (path.startsWith("/api/apartments/photos/")) {
            url = path.replace("{fileName}", apartmentPhoto);
        } else if (path.startsWith("/api/apartments/")) {
            url = path.replace("{id}", apartment.getId().toString())
                    .replace("{apartmentId}", apartment.getId().toString())
                    .replace("{fileName}", apartmentPhoto);
        } else if (path.startsWith("/api/bills/")) {
            url = path.replace("{fileName}", bill.getStoredFileName()).replace("{id}", bill.getId().toString());
        } else if (path.startsWith("/api/tickets/")) {
            url = path.replace("{fileName}", ticketPhoto).replace("{id}", ticket.getId().toString());
        } else if (path.startsWith("/api/contacts/")) {
            url = path.replace("{id}", contact.getId().toString());
        } else if (path.startsWith("/api/notes/")) {
            url = path.replace("{id}", note.getId().toString());
        } else if (path.startsWith("/api/inspections/")) {
            url = path.replace("{id}", inspection.getId().toString())
                    .replace("{sectionId}", section.getId().toString())
                    .replace("{rowId}", row.getId().toString())
                    .replace("{photoId}", rowPhoto.getId().toString());
        } else if (path.startsWith("/api/applications/")) {
            url = path.replace("{fileName}", applicationFile);
        } else if (path.startsWith("/api/users/")) {
            url = path.replace("{id}", spareUser.getId().toString());
        }

        String key = method + " " + path;
        MockMultipartFile image = new MockMultipartFile("file", "p.png", "image/png", png());
        switch (key) {
            case "POST /api/apartments/{id}/photos", "POST /api/tickets/{id}/photos", "POST /api/inspections/rows/{rowId}/photos" -> {
                return multipart(url).file(image);
            }
            case "POST /api/apartments/{id}/protocols" -> {
                return multipart(url).file(new MockMultipartFile("file", "x.pdf", "application/pdf", "x".getBytes()))
                        .param("documentType", "OTHER");
            }
            case "POST /api/apartments/{id}/bills" -> {
                return multipart(url).file(new MockMultipartFile("file", "x.pdf", "application/pdf", "x".getBytes()));
            }
            case "POST /api/applications" -> {
                return multipart(url).file(new MockMultipartFile("files", "x.pdf", "application/pdf", "%PDF-1.4".getBytes()))
                        .param("apartmentId", apartment.getId().toString())
                        .param("applicantName", "Anna").param("applicantEmail", "anna@example.com");
            }
            default -> { }
        }

        var builder = request(HttpMethod.valueOf(method), url);
        if (path.equals("/api/applications") && method.equals("GET")) builder.param("apartmentId", emptyApartment.getId().toString());
        String body = switch (key) {
            case "POST /api/auth/login" -> "{\"username\": \"owner\", \"password\": \"" + TEST_PASSWORD + "\"}";
            case "POST /api/auth/verify-password" -> "{\"password\": \"" + TEST_PASSWORD + "\"}";
            case "POST /api/apartments" -> "{\"title\": \"New\"}";
            case "PUT /api/apartments/{id}/details" -> "{\"description\": \"d\"}";
            case "PUT /api/apartments/{id}/metadata" -> "[\"m\"]";
            case "PUT /api/apartments/{id}/photos/main" -> "{\"fileName\": \"" + apartmentPhoto + "\"}";
            case "PUT /api/bills/{id}/type" -> "{\"documentType\": \"proof\"}";
            case "PUT /api/bills/{id}/amount" -> "{\"amount\": 5, \"currency\": \"EUR\"}";
            case "POST /api/apartments/{apartmentId}/tickets" -> "{\"title\": \"T\"}";
            case "PATCH /api/tickets/{id}" -> "{\"status\": \"DONE\"}";
            case "POST /api/apartments/{apartmentId}/contacts", "PUT /api/contacts/{id}" -> "{\"name\": \"n\", \"value\": \"v\"}";
            case "POST /api/apartments/{apartmentId}/notes", "PUT /api/notes/{id}" -> "{\"content\": \"c\"}";
            case "POST /api/apartments/{apartmentId}/inspections", "PUT /api/inspections/{id}" -> "{}";
            case "POST /api/inspections/{id}/sections", "PUT /api/inspections/sections/{sectionId}" -> "{\"title\": \"s\"}";
            case "POST /api/inspections/sections/{sectionId}/rows", "PUT /api/inspections/rows/{rowId}" -> "{\"detail\": \"d\"}";
            case "POST /api/users" -> "{\"username\": \"made\", \"password\": \"x\", \"role\": \"TENANT\"}";
            case "PUT /api/users/{id}/apartment" -> "{\"apartmentId\": " + apartment.getId() + "}";
            case "PUT /api/users/{id}/email" -> "{\"email\": \"e@example.com\"}";
            default -> null;
        };
        if (path.equals("/api/apartments/{id}/presentation") && method.equals("PUT")) {
            builder.contentType(MediaType.TEXT_PLAIN).content("text");
        } else if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return builder;
    }
}
