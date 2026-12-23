package com.apartmentmanager.service;

import com.apartmentmanager.model.*;
import com.apartmentmanager.repository.*;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** The inspections of an apartment: sections, rows and the generated handover protocol. Pictures: {@link InspectionImageService}; the PDF drawing: {@link InspectionPdfService}. */
@Service
@RequiredArgsConstructor
public class InspectionService {

    /** The statuses a protocol row may have (the status columns of the PDF). A row may also have none yet. */
    private static final Set<String> ROW_STATUSES = Set.of("new", "normal", "defect", "missing");

    private final InspectionRepository inspectionRepository;
    private final InspectionSectionRepository sectionRepository;
    private final InspectionRowRepository rowRepository;
    private final InspectionRowPhotoRepository photoRepository;
    private final HandoverProtocolRepository protocolRepository;
    private final ApartmentService apartmentService;
    private final InspectionPdfService pdfService;

    @Value("${app.upload.dir:uploads}")
    private String uploadDir;

    @Transactional
    public Inspection create(Long apartmentId, Inspection inspection) {
        Apartment apartment = apartmentService.findById(apartmentId);
        inspection.setApartment(apartment);
        inspection.setCreatedAt(LocalDateTime.now());
        inspection.setUpdatedAt(LocalDateTime.now());
        checkSections(inspection.getSections());
        if (inspection.getSections() != null) {
            for (int i = 0; i < inspection.getSections().size(); i++) {
                InspectionSection s = inspection.getSections().get(i);
                s.setInspection(inspection);
                s.setSortOrder(i);
                if (s.getRows() != null) {
                    for (int j = 0; j < s.getRows().size(); j++) {
                        InspectionRow r = s.getRows().get(j);
                        r.setSection(s);
                        r.setSortOrder(j);
                    }
                }
            }
        }
        return inspectionRepository.save(inspection);
    }

    public Inspection getById(Long id) {
        return inspectionRepository.findById(id).orElseThrow(() -> new RuntimeException("Inspection not found"));
    }

    public List<Inspection> getByApartment(Long apartmentId) {
        return inspectionRepository.findByApartmentIdOrderByCreatedAtDesc(apartmentId);
    }

    @Transactional
    public Inspection update(Long id, Inspection update) {
        checkSections(update.getSections());
        Inspection existing = getById(id);
        if (update.getDocumentType() != null) existing.setDocumentType(update.getDocumentType());
        if (update.getDate() != null) existing.setDate(update.getDate());
        if (update.getTime() != null) existing.setTime(update.getTime());
        if (update.getCompanyName() != null) existing.setCompanyName(update.getCompanyName());
        if (update.getFirstName() != null) existing.setFirstName(update.getFirstName());
        if (update.getPreviousName() != null) existing.setPreviousName(update.getPreviousName());
        if (update.getPreviousFirstName() != null) existing.setPreviousFirstName(update.getPreviousFirstName());
        if (update.getPreviousAddress() != null) existing.setPreviousAddress(update.getPreviousAddress());
        if (update.getPreviousPostalCode() != null) existing.setPreviousPostalCode(update.getPreviousPostalCode());
        if (update.getPreviousCity() != null) existing.setPreviousCity(update.getPreviousCity());
        if (update.getPreviousPhone() != null) existing.setPreviousPhone(update.getPreviousPhone());
        if (update.getPreviousEmail() != null) existing.setPreviousEmail(update.getPreviousEmail());
        if (update.getCompanyAddress() != null) existing.setCompanyAddress(update.getCompanyAddress());
        if (update.getCompanyPostalCode() != null) existing.setCompanyPostalCode(update.getCompanyPostalCode());
        if (update.getCompanyCity() != null) existing.setCompanyCity(update.getCompanyCity());
        if (update.getCompanyPhone() != null) existing.setCompanyPhone(update.getCompanyPhone());
        if (update.getCompanyEmail() != null) existing.setCompanyEmail(update.getCompanyEmail());
        if (update.getProperty() != null) existing.setProperty(update.getProperty());
        if (update.getObjectNumber() != null) existing.setObjectNumber(update.getObjectNumber());
        if (update.getRentalObject() != null) existing.setRentalObject(update.getRentalObject());
        if (update.getIncomingParty() != null) existing.setIncomingParty(update.getIncomingParty());
        if (update.getConfirmationsJson() != null) existing.setConfirmationsJson(update.getConfirmationsJson());
        if (update.getSignaturesJson() != null) existing.setSignaturesJson(update.getSignaturesJson());
        if (update.getSections() != null) {
            Set<Long> updateIds = update.getSections().stream()
                .map(InspectionSection::getId).filter(Objects::nonNull).collect(Collectors.toSet());
            existing.getSections().removeIf(s -> !updateIds.contains(s.getId()));
            for (int i = 0; i < update.getSections().size(); i++) {
                InspectionSection us = update.getSections().get(i);
                if (us.getId() != null) {
                    InspectionSection es = existing.getSections().stream()
                        .filter(s -> us.getId().equals(s.getId())).findFirst().orElse(null);
                    if (es != null) {
                        es.setTitle(us.getTitle());
                        es.setSortOrder(i);
                        mergeRows(es, us);
                    }
                } else {
                    us.setInspection(existing);
                    us.setSortOrder(i);
                    if (us.getRows() != null) {
                        for (int j = 0; j < us.getRows().size(); j++) {
                            InspectionRow r = us.getRows().get(j);
                            r.setId(null);
                            r.setSection(us);
                            r.setSortOrder(j);
                            if (r.getPhotos() != null && !r.getPhotos().isEmpty()) {
                                List<InspectionRowPhoto> reattached = new ArrayList<>();
                                for (InspectionRowPhoto ph : r.getPhotos()) {
                                    if (ph.getId() == null) continue;
                                    InspectionRowPhoto dbPhoto = photoRepository.findById(ph.getId()).orElse(null);
                                    if (dbPhoto != null) {
                                        dbPhoto.setSortOrder(ph.getSortOrder());
                                        dbPhoto.setRow(r);
                                        reattached.add(dbPhoto);
                                    }
                                }
                                r.setPhotos(reattached);
                            }
                        }
                    }
                    existing.getSections().add(us);
                }
            }
        }
        existing.setUpdatedAt(LocalDateTime.now());
        return inspectionRepository.save(existing);
    }

    private void mergeRows(InspectionSection es, InspectionSection us) {
        Set<Long> updateRowIds = us.getRows().stream()
            .map(InspectionRow::getId).filter(Objects::nonNull).collect(Collectors.toSet());
        es.getRows().removeIf(r -> !updateRowIds.contains(r.getId()));
        for (int j = 0; j < us.getRows().size(); j++) {
            InspectionRow ur = us.getRows().get(j);
            if (ur.getId() != null) {
                InspectionRow er = es.getRows().stream()
                    .filter(r -> ur.getId().equals(r.getId())).findFirst().orElse(null);
                if (er != null) {
                    er.setDetail(ur.getDetail());
                    er.setText(ur.getText());
                    er.setStatus(ur.getStatus());
                    er.setCostShare(ur.getCostShare());
                    er.setSortOrder(j);
                }
            } else {
                ur.setId(null);
                ur.setSection(es);
                ur.setSortOrder(j);
                es.getRows().add(ur);
            }
        }
    }

    @Transactional
    public InspectionSection addSection(Long inspectionId, InspectionSection section) {
        checkRows(section.getRows());
        Inspection inspection = getById(inspectionId);
        List<InspectionSection> existing = sectionRepository.findByInspectionIdOrderBySortOrder(inspectionId);
        section.setSortOrder(existing.size());
        section.setInspection(inspection);
        return sectionRepository.save(section);
    }

    @Transactional
    public InspectionSection updateSection(Long sectionId, InspectionSection update) {
        checkRows(update.getRows());
        InspectionSection section = sectionRepository.findById(sectionId).orElseThrow();
        if (update.getTitle() != null) section.setTitle(update.getTitle());
        if (update.getRows() != null) {
            section.getRows().clear();
            for (int i = 0; i < update.getRows().size(); i++) {
                InspectionRow r = update.getRows().get(i);
                r.setSection(section);
                r.setSortOrder(i);
                section.getRows().add(r);
            }
        }
        return sectionRepository.save(section);
    }

    @Transactional
    public void deleteSection(Long sectionId) {
        sectionRepository.deleteById(sectionId);
    }

    @Transactional
    public InspectionRow addRow(Long sectionId, InspectionRow row) {
        checkStatus(row);
        InspectionSection section = sectionRepository.findById(sectionId).orElseThrow();
        List<InspectionRow> existing = rowRepository.findBySectionIdOrderBySortOrder(sectionId);
        row.setSortOrder(existing.size());
        row.setSection(section);
        return rowRepository.save(row);
    }

    @Transactional
    public InspectionRow updateRow(Long rowId, InspectionRow update) {
        checkStatus(update);
        InspectionRow row = rowRepository.findById(rowId).orElseThrow();
        if (update.getDetail() != null) row.setDetail(update.getDetail());
        if (update.getText() != null) row.setText(update.getText());
        if (update.getStatus() != null) row.setStatus(update.getStatus());
        if (update.getCostShare() != null) row.setCostShare(update.getCostShare());
        return rowRepository.save(row);
    }

    @Transactional
    public void deleteRow(Long rowId) {
        rowRepository.deleteById(rowId);
    }

    @Transactional
    public void delete(Long id) {
        inspectionRepository.deleteById(id);
    }

    private static void checkSections(List<InspectionSection> sections) {
        if (sections != null) sections.forEach(section -> checkRows(section.getRows()));
    }

    private static void checkRows(List<InspectionRow> rows) {
        if (rows != null) rows.forEach(InspectionService::checkStatus);
    }

    private static void checkStatus(InspectionRow row) {
        String status = row.getStatus();
        if (status != null && !status.isEmpty() && !ROW_STATUSES.contains(status)) {
            throw new InvalidInputException("Unknown row status");
        }
    }

    /** Renders the protocol PDF, stores it with the apartment's documents and links it to the inspection. */
    @Transactional
    public HandoverProtocol generatePdf(Long inspectionId, Map<String, String> labelMap) throws IOException {
        Inspection inspection = getById(inspectionId);
        byte[] pdf = pdfService.render(inspection, new PdfLabels(labelMap));

        String storedName = "inspection-" + inspectionId + "-" + UUID.randomUUID() + ".pdf";
        Path uploadPath = Paths.get(uploadDir).toAbsolutePath().normalize();
        Files.createDirectories(uploadPath);
        Files.write(uploadPath.resolve(storedName), pdf);

        HandoverProtocol protocol = new HandoverProtocol(storedName,
                "Uebergabeprotokoll_" + inspection.getDate() + ".pdf", "application/pdf",
                DocumentType.HANDOVER_PROTOCOL, inspection.getApartment());
        protocol = protocolRepository.save(protocol);
        inspection.setGeneratedProtocolId(protocol.getId());
        inspectionRepository.save(inspection);
        return protocol;
    }
}
