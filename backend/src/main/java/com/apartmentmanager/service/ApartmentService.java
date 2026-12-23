package com.apartmentmanager.service;

import com.apartmentmanager.model.Apartment;
import com.apartmentmanager.model.User;
import com.apartmentmanager.repository.ApartmentRepository;
import com.apartmentmanager.repository.TicketRepository;
import com.apartmentmanager.repository.BillPaymentRepository;
import com.apartmentmanager.repository.HandoverProtocolRepository;
import com.apartmentmanager.repository.UserRepository;
import com.apartmentmanager.repository.InspectionRepository;
import com.apartmentmanager.repository.ApplicationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ApartmentService {

    private final ApartmentRepository repository;
    private final PhotoStorageService photoStorage;
    private final TicketRepository ticketRepository;
    private final BillPaymentRepository billPaymentRepository;
    private final HandoverProtocolRepository handoverProtocolRepository;
    private final UserRepository userRepository;
    private final InspectionRepository inspectionRepository;
    private final ApplicationRepository applicationRepository;

    public List<Apartment> findAll() {
        return repository.findAllWithTenants();
    }

    public boolean isApartmentPhoto(String fileName) {
        return repository.existsByPhotoPath(fileName);
    }

    public Apartment findById(Long id) {
        return repository.findByIdWithTenants(id)
                .orElseThrow(() -> new RuntimeException("Apartment not found with id: " + id));
    }

    public Apartment save(Apartment apartment) {
        return repository.save(apartment);
    }

    @Transactional
    public void delete(Long id) {
        Apartment apartment = repository.findById(id)
                .orElseThrow(() -> new RuntimeException("Apartment not found with id: " + id));

        ticketRepository.deleteByApartment(apartment);

        billPaymentRepository.deleteByApartment(apartment);

        handoverProtocolRepository.deleteByApartment(apartment);

        inspectionRepository.deleteByApartment(apartment); // sections, rows and photo records go with each

        applicationRepository.deleteByApartment(apartment);

        for (User tenant : apartment.getTenants()) {
            tenant.setApartment(null);
            userRepository.save(tenant);
        }

        apartment.getContacts().clear();
        apartment.getPhotoPaths().clear();

        repository.deleteById(id);
    }
}
