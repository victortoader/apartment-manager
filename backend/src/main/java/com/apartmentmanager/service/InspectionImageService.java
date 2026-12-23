package com.apartmentmanager.service;

import com.apartmentmanager.knowledge.PdfLabels;
import com.apartmentmanager.model.*;
import com.apartmentmanager.repository.*;
import lombok.RequiredArgsConstructor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.apartmentmanager.service.PdfLayout.*;

/** Everything about the pictures of an inspection: row photos (upload, delete, zip) and how they are drawn in the PDF. */
@Service
@RequiredArgsConstructor
public class InspectionImageService {

    private final InspectionRepository inspectionRepository;
    private final InspectionRowRepository rowRepository;
    private final InspectionRowPhotoRepository photoRepository;
    private final PhotoStorageService photoStorage;

    /** A photo in the PDF's photo index: its number, the section it belongs to and the stored file. */
    record PhotoEntry(int id, String section, String detail, String storedFileName) {}

    @Transactional
    public InspectionRowPhoto uploadPhoto(Long rowId, MultipartFile file) throws IOException {
        InspectionRow row = rowRepository.findById(rowId).orElseThrow();
        String storedName = photoStorage.storeImage(file);
        InspectionRowPhoto photo = new InspectionRowPhoto();
        photo.setStoredFileName(storedName);
        photo.setOriginalFileName(file.getOriginalFilename());
        photo.setSortOrder(row.getPhotos().size());
        photo.setRow(row);
        return photoRepository.save(photo);
    }

    @Transactional
    public void deletePhoto(Long photoId) {
        photoRepository.deleteById(photoId);
    }

    @Transactional
    public byte[] downloadPhotosZip(Long inspectionId) throws IOException {
        Inspection inspection = inspectionRepository.findById(inspectionId).orElseThrow(() -> new RuntimeException("Inspection not found"));
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        int idx = 1;
        try (ZipOutputStream zos = new ZipOutputStream(outputStream)) {
            if (inspection.getSections() != null) {
                for (InspectionSection section : inspection.getSections()) {
                    if (section.getRows() != null) {
                        for (InspectionRow row : section.getRows()) {
                            if (row.getPhotos() != null) {
                                for (InspectionRowPhoto ph : row.getPhotos()) {
                                    Path file = photoStorage.load(ph.getStoredFileName());
                                    if (Files.exists(file)) {
                                        String name = String.format("%02d_%s", idx, safeZipName(ph.getOriginalFileName()));
                                        zos.putNextEntry(new ZipEntry(name));
                                        Files.copy(file, zos);
                                        zos.closeEntry();
                                        idx++;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return outputStream.toByteArray();
    }

    private String safeZipName(String original) {
        if (original == null || original.isBlank()) return "photo";
        String name = original.replace("\\", "/");
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        name = name.replaceAll("[^a-zA-Z0-9._\\- ]", "_");
        return name.isBlank() ? "photo" : name;
    }

    void drawSignatureImage(PDPageContentStream contentStream, PDDocument doc, String dataUrl, float cursorX, float baselineY, float maxWidth, float maxHeight) throws IOException {
        if (dataUrl == null || dataUrl.isBlank() || !dataUrl.startsWith("data:image/")) return;
        int commaIndex = dataUrl.indexOf(',');
        if (commaIndex < 0) return;
        try {
            byte[] bytes = Base64.getDecoder().decode(dataUrl.substring(commaIndex + 1));
            PDImageXObject img = PDImageXObject.createFromByteArray(doc, bytes, "signature");
            float scale = Math.min(maxWidth / img.getWidth(), maxHeight / img.getHeight());
            float imageWidth = img.getWidth() * scale;
            float imageHeight = img.getHeight() * scale;
            contentStream.drawImage(img, cursorX + (maxWidth - imageWidth) / 2, baselineY + 1, imageWidth, imageHeight); // above the line
        } catch (Exception ignored) {}
    }

    void addPhotoAppendix(PDDocument doc, List<PhotoEntry> photos, List<PDPage> pages, PdfLabels labels) throws IOException {
        PDPage page = new PDPage(PDRectangle.A4);
        doc.addPage(page);
        pages.add(page);
        PDPageContentStream contentStream = new PDPageContentStream(doc, page);
        float cursorY = PAGE_H - MARGIN_TOP;
        contentStream.beginText(); contentStream.setFont(FONT_BOLD, 16); contentStream.newLineAtOffset(MARGIN_LEFT, cursorY); contentStream.showText(labels.get("photoIndex")); contentStream.endText();
        cursorY -= 30;

        // Two photos per row, each at most half the page wide, so neighbouring photos can be compared side by side.
        final float gap = 14f;
        final float cellWidth = (CONTENT_WIDTH - gap) / 2f;
        final float maxCellHeight = 320f;
        final float captionSpace = 28f;
        for (int first = 0; first < photos.size(); first += 2) {
            List<PhotoEntry> row = photos.subList(first, Math.min(first + 2, photos.size()));

            // Load the pictures first: the row is as tall as its tallest picture.
            List<PDImageXObject> images = new ArrayList<>();
            float rowHeight = 0;
            for (PhotoEntry photo : row) {
                PDImageXObject img = null;
                try {
                    Path imgPath = photoStorage.load(photo.storedFileName());
                    if (Files.exists(imgPath)) img = PDImageXObject.createFromFileByContent(imgPath.toFile(), doc);
                } catch (Exception ignored) {}
                images.add(img);
                if (img != null) rowHeight = Math.max(rowHeight, img.getHeight() * Math.min(cellWidth / img.getWidth(), maxCellHeight / img.getHeight()));
            }
            rowHeight += captionSpace;

            if (cursorY - rowHeight < MARGIN_BOTTOM) {
                contentStream.close();
                page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                pages.add(page);
                contentStream = new PDPageContentStream(doc, page);
                cursorY = PAGE_H - MARGIN_TOP - 10;
            }

            for (int column = 0; column < row.size(); column++) {
                PDImageXObject img = images.get(column);
                float cellX = MARGIN_LEFT + column * (cellWidth + gap);
                float imageHeight = 0;
                if (img != null) {
                    float scale = Math.min(cellWidth / img.getWidth(), maxCellHeight / img.getHeight());
                    float imageWidth = img.getWidth() * scale;
                    imageHeight = img.getHeight() * scale;
                    contentStream.drawImage(img, cellX + (cellWidth - imageWidth) / 2, cursorY - imageHeight, imageWidth, imageHeight);
                }
                PhotoEntry photo = row.get(column);
                String caption = "(" + photo.id() + ") " + photo.section();
                contentStream.beginText(); contentStream.setFont(FONT, 8);
                contentStream.newLineAtOffset(cellX + (cellWidth - textWidth(caption, 8)) / 2, cursorY - imageHeight - 14);
                contentStream.showText(caption);
                contentStream.endText();
            }
            cursorY -= rowHeight;
        }
        contentStream.close();
    }
}
