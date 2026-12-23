package com.apartmentmanager.service;

import com.apartmentmanager.model.Apartment;
import com.apartmentmanager.model.Ticket;
import com.apartmentmanager.model.TicketStatus;
import com.apartmentmanager.model.User;
import com.apartmentmanager.repository.ApartmentRepository;
import com.apartmentmanager.repository.TicketRepository;
import com.apartmentmanager.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TicketService {

    private final TicketRepository ticketRepository;
    private final ApartmentRepository apartmentRepository;
    private final UserRepository userRepository;

    public Ticket create(String title, String description, Long apartmentId, Long userId) {
        Apartment apartment = apartmentRepository.findById(apartmentId)
                .orElseThrow(() -> new RuntimeException("Apartment not found"));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("User not found"));

        Ticket ticket = new Ticket(title, description, apartment, user);
        return ticketRepository.save(ticket);
    }

    public List<Ticket> findAll() {
        return ticketRepository.findAllWithApartmentAndUser();
    }

    public List<Ticket> findByApartmentId(Long apartmentId) {
        return ticketRepository.findByApartmentIdWithUser(apartmentId);
    }

    public List<Ticket> findByUserId(Long userId) {
        return ticketRepository.findByCreatedByIdWithUser(userId);
    }

    public java.util.Optional<Ticket> findByPhotoPath(String fileName) {
        return ticketRepository.findByPhotoPath(fileName).stream().findFirst();
    }

    public Ticket findById(Long id) {
        return ticketRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Ticket not found"));
    }

    public Ticket updateStatus(Long id, TicketStatus status) {
        Ticket ticket = ticketRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Ticket not found"));
        ticket.setStatus(status);
        ticket.setUpdatedAt(LocalDateTime.now());
        return ticketRepository.save(ticket);
    }

    public Ticket save(Ticket ticket) {
        ticket.setUpdatedAt(LocalDateTime.now());
        return ticketRepository.save(ticket);
    }

    public long countUnreadForUser(Long userId) {
        return ticketRepository.countUnreadForUser(userId);
    }

    public List<Ticket> findUnreadForUser(Long userId) {
        return ticketRepository.findUnreadForUser(userId);
    }

    public void markAsRead(Long ticketId, Long userId) {
        if (!ticketRepository.existsById(ticketId)) {
            throw new RuntimeException("Ticket not found");
        }
        if (!userRepository.existsById(userId)) {
            throw new RuntimeException("User not found");
        }
        try {
            ticketRepository.insertReadMarker(ticketId, userId);
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            // A concurrent request marked it read first: the ticket is read, which is the goal.
        }
    }
}
