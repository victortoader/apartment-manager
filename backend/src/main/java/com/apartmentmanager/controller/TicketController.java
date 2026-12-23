package com.apartmentmanager.controller;

import com.apartmentmanager.audit.Audited;
import com.apartmentmanager.model.Role;
import com.apartmentmanager.model.Ticket;
import com.apartmentmanager.model.TicketStatus;
import com.apartmentmanager.model.User;
import com.apartmentmanager.repository.UserRepository;
import com.apartmentmanager.service.PhotoStorageService;
import com.apartmentmanager.service.TicketService;
import com.apartmentmanager.knowledge.Vocabulary;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import jakarta.servlet.http.HttpServletRequest;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class TicketController {

    private final TicketService ticketService;
    private final UserRepository userRepository;
    private final PhotoStorageService photoStorageService;

    @Audited(action = "TICKET_CREATED", message = "Created ticket #{result.id} in apartment #{apartmentId}: {body['title']}")
    @PostMapping("/apartments/{apartmentId}/tickets")
    public ResponseEntity<?> createTicket(@PathVariable Long apartmentId,
                                          @RequestBody Map<String, String> body,
                                          Authentication auth) {
        String title = body.get("title");
        if (Vocabulary.get().isRequired("ticketTitle") && (title == null || title.isBlank())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Title is required"));
        }

        User user = userRepository.findByUsername(auth.getName()).orElseThrow();

        if (user.getRole() == Role.TENANT) {
            if (user.getApartment() == null || !user.getApartment().getId().equals(apartmentId)) {
                return ResponseEntity.status(403).body(Map.of("error", "Access denied"));
            }
        }

        Ticket ticket = ticketService.create(
                title,
                body.get("description"),
                apartmentId,
                user.getId());
        return ResponseEntity.ok(ticket);
    }

    @GetMapping("/apartments/{apartmentId}/tickets")
    public List<Ticket> getTicketsByApartment(@PathVariable Long apartmentId, Authentication auth) {
        User user = userRepository.findByUsername(auth.getName()).orElseThrow();

        if (user.getRole() == Role.TENANT) {
            if (user.getApartment() == null || !user.getApartment().getId().equals(apartmentId)) {
                return List.of();
            }
        }

        return ticketService.findByApartmentId(apartmentId);
    }

    @GetMapping("/tickets")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public List<Ticket> getAllTickets(Authentication auth) {
        User user = userRepository.findByUsername(auth.getName()).orElseThrow();
        List<Ticket> tickets = ticketService.findAll();
        for (Ticket ticket : tickets) {
            ticketService.markAsRead(ticket.getId(), user.getId());
        }
        return tickets;
    }

    @GetMapping("/tickets/unread/count")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public Map<String, Long> getUnreadCount(Authentication auth) {
        User user = userRepository.findByUsername(auth.getName()).orElseThrow();
        return Map.of("count", ticketService.countUnreadForUser(user.getId()));
    }

    @GetMapping("/tickets/unread")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public List<Ticket> getUnreadTickets(Authentication auth) {
        User user = userRepository.findByUsername(auth.getName()).orElseThrow();
        return ticketService.findUnreadForUser(user.getId());
    }

    @PostMapping("/tickets/{id}/read")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<?> markTicketAsRead(@PathVariable Long id, Authentication auth) {
        User user = userRepository.findByUsername(auth.getName()).orElseThrow();
        ticketService.markAsRead(id, user.getId());
        return ResponseEntity.ok().build();
    }

    @GetMapping("/tickets/{id}")
    public ResponseEntity<?> getTicket(@PathVariable Long id, Authentication auth) {
        User user = userRepository.findByUsername(auth.getName()).orElseThrow();
        Ticket ticket = ticketService.findById(id);

        if (user.getRole() == Role.TENANT) {
            if (!isOpenTo(user, ticket)) {
                return ResponseEntity.status(403).body(Map.of("error", "Access denied"));
            }
        } else {
            ticketService.markAsRead(id, user.getId());
        }

        return ResponseEntity.ok(ticket);
    }

    @Audited(action = "TICKET_STATUS_UPDATED", message = "Updated ticket #{id} status to {body['status']}")
    @PatchMapping("/tickets/{id}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<?> updateTicketStatus(@PathVariable Long id,
                                                @RequestBody Map<String, String> body) {
        String requested = body.get("status");
        if (requested == null || !Vocabulary.get().allowed("ticketStatus").contains(requested)) {
            return ResponseEntity.badRequest().body(Map.of("error", "Unknown ticket status"));
        }
        TicketStatus status = TicketStatus.valueOf(requested);
        Ticket ticket = ticketService.updateStatus(id, status);
        return ResponseEntity.ok(ticket);
    }

    @Audited(action = "TICKET_PHOTO_UPLOADED", message = "Uploaded photo to ticket #{id}")
    @PostMapping("/tickets/{id}/photos")
    public ResponseEntity<?> uploadPhoto(@PathVariable Long id,
                                         @RequestParam("file") MultipartFile file,
                                         Authentication auth) {
        User user = userRepository.findByUsername(auth.getName()).orElseThrow();
        Ticket ticket = ticketService.findById(id);

        if (user.getRole() == Role.TENANT) {
            if (!isOpenTo(user, ticket)) {
                return ResponseEntity.status(403).body(Map.of("error", "Access denied"));
            }
            int limit = Vocabulary.get().ticketPhotoLimit();
            if (ticket.getPhotoPaths().size() >= limit) {
                return ResponseEntity.badRequest().body(Map.of("error", "Maximum " + limit + " photos per ticket"));
            }
        }

        try {
            String fileName = photoStorageService.storeImage(file); // refuses anything that is not an image
            ticket.getPhotoPaths().add(fileName);
            ticketService.save(ticket);
            return ResponseEntity.ok(ticket);
        } catch (IOException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    @GetMapping("/tickets/photos/{fileName}")
    public ResponseEntity<?> getPhoto(@PathVariable String fileName, Authentication auth) {
        Ticket ticket = ticketService.findByPhotoPath(fileName).orElse(null);
        if (ticket == null) {
            return ResponseEntity.notFound().build();
        }

        User user = userRepository.findByUsername(auth.getName()).orElseThrow();
        if (user.getRole() == Role.TENANT) {
            if (!isOpenTo(user, ticket)) {
                return ResponseEntity.status(403).body(Map.of("error", "Access denied"));
            }
        }

        try {
            Path filePath = photoStorageService.load(fileName);
            Resource resource = new UrlResource(filePath.toUri());
            if (resource.exists()) {
                return ResponseEntity.ok()
                        .contentType(photoStorageService.contentType(fileName))
                        .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                        .body(resource);
            }
            return ResponseEntity.notFound().build();
        } catch (Exception e) {
            return ResponseEntity.notFound().build();
        }
    }

    /** A tenant reaches a ticket they created, as long as its apartment is still their assigned apartment. */
    private static boolean isOpenTo(User tenant, Ticket ticket) {
        return ticket.getCreatedBy() != null && ticket.getCreatedBy().getId().equals(tenant.getId())
                && tenant.getApartment() != null && ticket.getApartment() != null
                && ticket.getApartment().getId().equals(tenant.getApartment().getId());
    }
}
