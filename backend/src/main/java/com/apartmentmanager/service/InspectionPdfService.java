package com.apartmentmanager.service;

import com.apartmentmanager.model.*;
import lombok.RequiredArgsConstructor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.apartmentmanager.service.InspectionImageService.PhotoEntry;

import static com.apartmentmanager.service.PdfLayout.*;

/** Draws the handover protocol: title, tenants, rooms table, confirmations and signatures; pictures come from {@link InspectionImageService}. */
@Service
@RequiredArgsConstructor
public class InspectionPdfService {

    private final InspectionImageService images;

    /** The protocol as PDF bytes. Throws IllegalStateException when the signatures are missing or invalid. */
    public byte[] render(Inspection inspection, PdfLabels labels) throws IOException {
        validateSignatures(inspection);

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument()) {
            List<PDPage> pages = new ArrayList<>();
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            pages.add(page);
            PDPageContentStream contentStream = new PDPageContentStream(doc, page);
            float cursorY = PAGE_H - MARGIN_TOP;

            cursorY = drawTitle(contentStream, inspection, cursorY, labels);
            cursorY -= 10;
            cursorY = drawTenantSections(contentStream, inspection, cursorY, labels);
            cursorY -= 8;
            cursorY = drawPropertyMetadata(contentStream, inspection, cursorY, labels);
            cursorY -= 8;

            List<PhotoEntry> allPhotos = new ArrayList<>();
            int photoCounter = 1;

            if (inspection.getSections() != null) {
                for (InspectionSection section : inspection.getSections()) {
                    if (cursorY < 120) { cursorY = addPage(doc, pages, contentStream); contentStream = new PDPageContentStream(doc, pages.get(pages.size()-1)); }
                    cursorY = drawSectionTitle(contentStream, section.getTitle(), cursorY);
                    cursorY -= 4;
                    float[] columnWidths = tableColumnWidths();
                    cursorY = drawTableHeader(contentStream, cursorY, columnWidths, labels);
                    if (section.getRows() != null) {
                        for (InspectionRow row : section.getRows()) {
                            if (cursorY < 80) { cursorY = addPage(doc, pages, contentStream); contentStream = new PDPageContentStream(doc, pages.get(pages.size()-1)); cursorY = drawTableHeader(contentStream, cursorY, columnWidths, labels); }
                            List<Integer> refs = new ArrayList<>();
                            if (row.getPhotos() != null) {
                                for (InspectionRowPhoto ph : row.getPhotos()) {
                                    refs.add(photoCounter);
                                    allPhotos.add(new PhotoEntry(photoCounter, section.getTitle(), row.getDetail(), ph.getStoredFileName()));
                                    photoCounter++;
                                }
                            }
                            cursorY = drawTableRow(contentStream, row, cursorY, columnWidths, refs);
                            cursorY -= 2;
                        }
                        if (section.getRows().isEmpty()) {
                            if (cursorY < 80) { cursorY = addPage(doc, pages, contentStream); contentStream = new PDPageContentStream(doc, pages.get(pages.size()-1)); cursorY = drawTableHeader(contentStream, cursorY, columnWidths, labels); }
                            cursorY = drawTableRow(contentStream, new InspectionRow(), cursorY, columnWidths, Collections.emptyList());
                            cursorY -= 2;
                        }
                    }
                    cursorY -= 6;
                }
            }

            cursorY -= 8;
            if (cursorY < 140) { cursorY = addPage(doc, pages, contentStream); contentStream = new PDPageContentStream(doc, pages.get(pages.size()-1)); }
            cursorY = drawConfirmations(contentStream, inspection, cursorY, labels);
            cursorY -= 12;
            contentStream.close();
            drawSignatures(doc, pages, inspection, cursorY, labels);

            if (!allPhotos.isEmpty()) {
                images.addPhotoAppendix(doc, allPhotos, pages, labels);
            }
            drawFooter(doc, pages, labels);
            doc.save(outputStream);
        }
        return outputStream.toByteArray();
    }

    private float addPage(PDDocument doc, List<PDPage> pages, PDPageContentStream contentStream) throws IOException {
        contentStream.close();
        PDPage page = new PDPage(PDRectangle.A4);
        doc.addPage(page);
        pages.add(page);
        return PAGE_H - MARGIN_TOP;
    }

    private float drawTitle(PDPageContentStream contentStream, Inspection inspection, float cursorY, PdfLabels labels) throws IOException {
        String title = (inspection.getDocumentType() != null ? inspection.getDocumentType() : "Uebergabeprotokoll")
                + " " + labels.get("datePrefix") + " " + (inspection.getDate() != null ? inspection.getDate().format(DateTimeFormatter.ofPattern("dd.MM.yyyy")) : "")
                + ", " + (inspection.getTime() != null ? inspection.getTime().format(DateTimeFormatter.ofPattern("HH:mm")) : "");
        contentStream.beginText(); contentStream.setFont(FONT_BOLD, 16); contentStream.newLineAtOffset(MARGIN_LEFT, cursorY); contentStream.showText(title); contentStream.endText();
        return cursorY - 22;
    }

    private float drawTenantSections(PDPageContentStream contentStream, Inspection inspection, float cursorY, PdfLabels labels) throws IOException {
        String[][] fieldsOut = {
            {labels.get("firstName"), nullToEmpty(inspection.getPreviousFirstName())},
            {labels.get("name"), nullToEmpty(inspection.getPreviousName())},
            {labels.get("address"), nullToEmpty(inspection.getPreviousAddress())},
            {labels.get("postalCode"), nullToEmpty(inspection.getPreviousPostalCode())},
            {labels.get("city"), nullToEmpty(inspection.getPreviousCity())},
            {labels.get("phone"), nullToEmpty(inspection.getPreviousPhone())},
            {labels.get("email"), nullToEmpty(inspection.getPreviousEmail())}
        };
        String[][] fieldsIn = {
            {labels.get("firstName"), nullToEmpty(inspection.getFirstName())},
            {labels.get("name"), nullToEmpty(inspection.getCompanyName())},
            {labels.get("address"), nullToEmpty(inspection.getCompanyAddress())},
            {labels.get("postalCode"), nullToEmpty(inspection.getCompanyPostalCode())},
            {labels.get("city"), nullToEmpty(inspection.getCompanyCity())},
            {labels.get("phone"), nullToEmpty(inspection.getCompanyPhone())},
            {labels.get("email"), nullToEmpty(inspection.getCompanyEmail())}
        };

        float halfContentWidth = CONTENT_WIDTH / 2;
        float headingHeight = 16, rowHeight = 14;
        int rows = fieldsOut.length;

        float maxLabelWidth = 0;
        for (String[] field : fieldsOut) maxLabelWidth = Math.max(maxLabelWidth, boldTextWidth(field[0] + ":", 9));
        for (String[] field : fieldsIn) maxLabelWidth = Math.max(maxLabelWidth, boldTextWidth(field[0] + ":", 9));
        float labelWidth = Math.min(maxLabelWidth + 12, halfContentWidth - 60);

        float[] rowHeights = new float[rows];
        float totalHeight = headingHeight;
        for (int fieldIndex = 0; fieldIndex < rows; fieldIndex++) {
            int lines = Math.max(wrapText(nullToEmpty(fieldsOut[fieldIndex][1]), 9f, halfContentWidth - labelWidth - 8).size(),
                                 wrapText(nullToEmpty(fieldsIn[fieldIndex][1]), 9f, halfContentWidth - labelWidth - 8).size());
            float cellHeight = Math.max(rowHeight, (lines - 1) * 11 + 13);
            rowHeights[fieldIndex] = cellHeight;
            totalHeight += cellHeight;
        }

        for (int column = 0; column < 2; column++) {
            String[][] fields = column == 0 ? fieldsOut : fieldsIn;
            float tableX = MARGIN_LEFT + column * halfContentWidth;
            float tableTop = cursorY;
            float tableBottom = cursorY - totalHeight;

            contentStream.setStrokingColor(0.6f, 0.6f, 0.6f);
            contentStream.setLineWidth(0.5f);
            contentStream.addRect(tableX, tableBottom, halfContentWidth, tableTop - tableBottom);
            contentStream.stroke();
            contentStream.moveTo(tableX, tableTop - headingHeight); contentStream.lineTo(tableX + halfContentWidth, tableTop - headingHeight); contentStream.stroke();
            float separatorY = tableTop - headingHeight;
            for (int fieldIndex = 0; fieldIndex < rows - 1; fieldIndex++) {
                separatorY -= rowHeights[fieldIndex];
                contentStream.moveTo(tableX, separatorY); contentStream.lineTo(tableX + halfContentWidth, separatorY); contentStream.stroke();
            }
            contentStream.moveTo(tableX + labelWidth, tableBottom); contentStream.lineTo(tableX + labelWidth, tableTop); contentStream.stroke();
            contentStream.setNonStrokingColor(0, 0, 0);

            contentStream.beginText(); contentStream.setFont(FONT_BOLD, 10);
            contentStream.newLineAtOffset(tableX + 4, tableTop - headingHeight + 4);
            contentStream.showText(column == 0 ? labels.get("outTenant") : labels.get("inTenant"));
            contentStream.endText();

            float rowY = tableTop - headingHeight;
            for (int fieldIndex = 0; fieldIndex < rows; fieldIndex++) {
                float cellHeight = rowHeights[fieldIndex];
                contentStream.beginText(); contentStream.setFont(FONT_BOLD, 9);
                contentStream.newLineAtOffset(tableX + 4, rowY - cellHeight + 4);
                contentStream.showText(fields[fieldIndex][0] + ":");
                contentStream.endText();

                List<String> valueLines = wrapText(nullToEmpty(fields[fieldIndex][1]), 9f, halfContentWidth - labelWidth - 8);
                contentStream.beginText(); contentStream.setFont(FONT, 9); contentStream.setLeading(11);
                contentStream.newLineAtOffset(tableX + labelWidth + 4, rowY - 9);
                for (String line : valueLines) { contentStream.showText(line); contentStream.newLine(); }
                contentStream.endText();

                rowY -= cellHeight;
            }
        }
        return cursorY - totalHeight;
    }

    private float drawPropertyMetadata(PDPageContentStream contentStream, Inspection inspection, float cursorY, PdfLabels labels) throws IOException {
        String[][] fields = {
            {labels.get("property"), nullToEmpty(inspection.getProperty())},
            {labels.get("objectNumber"), nullToEmpty(inspection.getObjectNumber())},
            {labels.get("rentalObject"), nullToEmpty(inspection.getRentalObject())},
            {labels.get("incomingParty"), nullToEmpty(inspection.getIncomingParty())}
        };
        float halfContentWidth = CONTENT_WIDTH / 2;
        for (int index = 0; index < fields.length; index++) {
            float cursorX = index < 2 ? MARGIN_LEFT : MARGIN_LEFT + halfContentWidth;
            float rowY = cursorY - (index % 2) * 16;
            contentStream.beginText(); contentStream.setFont(FONT_BOLD, 9); contentStream.newLineAtOffset(cursorX, rowY); contentStream.showText(fields[index][0] + ":"); contentStream.endText();
            contentStream.beginText(); contentStream.setFont(FONT, 9); contentStream.newLineAtOffset(cursorX + 80, rowY); contentStream.showText(fields[index][1]); contentStream.endText();
        }
        return cursorY - 36;
    }

    private float[] tableColumnWidths() {
        float contentWidth = CONTENT_WIDTH;
        return new float[]{contentWidth*0.19f, contentWidth*0.37f, contentWidth*0.07f, contentWidth*0.07f, contentWidth*0.08f, contentWidth*0.07f, contentWidth*0.07f, contentWidth*0.08f};
    }

    private float drawSectionTitle(PDPageContentStream contentStream, String title, float cursorY) throws IOException {
        contentStream.beginText(); contentStream.setFont(FONT_BOLD, 11); contentStream.newLineAtOffset(MARGIN_LEFT, cursorY); contentStream.showText(title); contentStream.endText();
        return cursorY - 16;
    }

    private float drawTableHeader(PDPageContentStream contentStream, float cursorY, float[] columnWidths, PdfLabels labels) throws IOException {
        String[] headers = {labels.get("detail"), labels.get("text"), labels.get("photos"), labels.get("new"), labels.get("normal"), labels.get("defect"), labels.get("missing"), labels.get("costShare")};
        float cursorX = MARGIN_LEFT, rowHeight = 14;
        contentStream.setStrokingColor(0.74f, 0.74f, 0.74f);
        contentStream.setLineWidth(0.5f);
        for (int i = 0; i < headers.length; i++) { contentStream.addRect(cursorX, cursorY - rowHeight, columnWidths[i], rowHeight); cursorX += columnWidths[i]; }
        contentStream.stroke();
        cursorX = MARGIN_LEFT;
        for (int i = 0; i < headers.length; i++) {
            contentStream.beginText(); contentStream.setFont(FONT_BOLD, 7.5f); contentStream.setNonStrokingColor(0.33f, 0.33f, 0.33f);
            contentStream.newLineAtOffset(cursorX + (columnWidths[i] - textWidth(headers[i], 7.5f)) / 2, cursorY - rowHeight + 4); contentStream.showText(headers[i]); contentStream.endText();
            cursorX += columnWidths[i];
        }
        contentStream.setNonStrokingColor(0, 0, 0);
        return cursorY - rowHeight;
    }

    private float drawTableRow(PDPageContentStream contentStream, InspectionRow row, float cursorY, float[] columnWidths, List<Integer> refs) throws IOException {
        float cursorX = MARGIN_LEFT;
        String text = nullToEmpty(row.getText());
        float rowHeight = Math.max(18, text.length() > 60 ? 18 + (text.length() / 60) * 10 : 18);
        contentStream.setStrokingColor(0.74f, 0.74f, 0.74f); contentStream.setLineWidth(0.5f);
        for (int i = 0; i < columnWidths.length; i++) { contentStream.addRect(cursorX, cursorY - rowHeight, columnWidths[i], rowHeight); cursorX += columnWidths[i]; }
        contentStream.stroke();
        cursorX = MARGIN_LEFT;

        contentStream.beginText(); contentStream.setFont(FONT, 8.5f); contentStream.newLineAtOffset(cursorX + 3, cursorY - 12); contentStream.showText(nullToEmpty(row.getDetail())); contentStream.endText();
        cursorX += columnWidths[0];

        contentStream.beginText(); contentStream.setFont(FONT, 8.5f); contentStream.setLeading(10); contentStream.newLineAtOffset(cursorX + 3, cursorY - 12);
        float lineWidth = 0;
        for (String word : text.split(" ")) {
            float wordWidth = textWidth(word + " ", 8.5f);
            if (lineWidth + wordWidth > columnWidths[1] - 6) { contentStream.newLine(); lineWidth = 0; }
            contentStream.showText(word + " "); lineWidth += wordWidth;
        }
        contentStream.endText();
        cursorX += columnWidths[1];

        String circled = refs.stream().map(this::circled).collect(Collectors.joining(" "));
        contentStream.beginText(); contentStream.setFont(FONT, 8); contentStream.newLineAtOffset(cursorX + (columnWidths[2] - textWidth(circled, 8)) / 2, cursorY - 12); contentStream.showText(circled); contentStream.endText();
        cursorX += columnWidths[2];

        String status = row.getStatus() != null ? row.getStatus() : "";
        String[] statusKeys = {"new", "normal", "defect", "missing"};
        for (int i = 0; i < statusKeys.length; i++) {
            if (statusKeys[i].equals(status)) {
                contentStream.setLineWidth(1.2f);
                float checkCenterX = cursorX + columnWidths[3] / 2, checkCenterY = cursorY - 8;
                contentStream.moveTo(checkCenterX - 3, checkCenterY - 1); contentStream.lineTo(checkCenterX, checkCenterY + 3); contentStream.lineTo(checkCenterX + 4, checkCenterY - 3);
                contentStream.stroke();
            }
            cursorX += columnWidths[3];
        }

        contentStream.beginText(); contentStream.setFont(FONT, 8.5f); contentStream.newLineAtOffset(cursorX + 3, cursorY - 12); contentStream.showText(nullToEmpty(row.getCostShare())); contentStream.endText();
        return cursorY - rowHeight;
    }

    @SuppressWarnings("unchecked")
    private float drawConfirmations(PDPageContentStream contentStream, Inspection inspection, float cursorY, PdfLabels labels) throws IOException {
        contentStream.beginText(); contentStream.setFont(FONT_BOLD, 11); contentStream.newLineAtOffset(MARGIN_LEFT, cursorY); contentStream.showText(labels.get("confirmations")); contentStream.endText();
        cursorY -= 16;
        if (inspection.getConfirmationsJson() != null && !inspection.getConfirmationsJson().isEmpty()) {
            try {
                List<String> confirmations = new tools.jackson.databind.ObjectMapper().readValue(inspection.getConfirmationsJson(), List.class);
                contentStream.beginText(); contentStream.setFont(FONT, 9); contentStream.setLeading(13); contentStream.newLineAtOffset(MARGIN_LEFT, cursorY);
                for (String confirmation : confirmations) { contentStream.showText("\u2022 " + confirmation); contentStream.newLine(); cursorY -= 13; }
                contentStream.endText();
            } catch (Exception ignored) {}
        }
        return cursorY;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, String>> parseSignatures(Inspection inspection) {
        List<Map<String, String>> sigs = new ArrayList<>();
        if (inspection.getSignaturesJson() != null && !inspection.getSignaturesJson().isEmpty()) {
            try {
                sigs.addAll(new tools.jackson.databind.ObjectMapper().readValue(inspection.getSignaturesJson(), List.class));
            } catch (Exception ignored) {}
        }
        return sigs;
    }

    private void validateSignatures(Inspection inspection) {
        List<Map<String, String>> sigs = parseSignatures(inspection);
        if (sigs.isEmpty()) {
            throw new IllegalStateException("Signatures are required before generating the PDF");
        }
        for (int index = 0; index < sigs.size(); index++) {
            String sig = sigs.get(index).get("signature");
            if (sig == null || sig.isBlank() || !sig.startsWith("data:image/")) {
                throw new IllegalStateException("All signatures must be drawn before generating the PDF");
            }
            int commaIndex = sig.indexOf(',');
            if (commaIndex < 0) {
                throw new IllegalStateException("Invalid signature data format");
            }
            try {
                Base64.getDecoder().decode(sig.substring(commaIndex + 1));
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException("Invalid signature image data");
            }
        }
    }

    private void drawSignatures(PDDocument doc, List<PDPage> pages, Inspection inspection, float cursorY, PdfLabels labels) throws IOException {
        List<Map<String, String>> sigs = parseSignatures(inspection);
        if (sigs.isEmpty()) {
            sigs.add(singletonMap("role", "Moving in tenant"));
            sigs.add(singletonMap("role", "admin"));
        }

        float halfContentWidth = CONTENT_WIDTH / 2;
        float blockHeight = 28 + SIGNATURE_HEIGHT + 12; // name line(s), the signature, and a gap before the next row

        PDPageContentStream contentStream = new PDPageContentStream(doc, pages.get(pages.size() - 1),
                PDPageContentStream.AppendMode.APPEND, true, false);
        contentStream.beginText(); contentStream.setFont(FONT_BOLD, 11); contentStream.newLineAtOffset(MARGIN_LEFT, cursorY); contentStream.showText(labels.get("signatures")); contentStream.endText();
        cursorY -= 20;

        for (int index = 0; index < sigs.size(); index++) {
            if (index % 2 == 0 && index > 0 && cursorY - blockHeight < MARGIN_BOTTOM + 40) {
                cursorY = addPage(doc, pages, contentStream);
                contentStream = new PDPageContentStream(doc, pages.get(pages.size() - 1),
                        PDPageContentStream.AppendMode.APPEND, true, false);
            }
            Map<String, String> sig = sigs.get(index);
            float signatureX = MARGIN_LEFT + (index % 2) * halfContentWidth;
            String role = sig.getOrDefault("role", "");
            String name = sig.getOrDefault("name", "");
            String city = sig.getOrDefault("city", "");
            String info = String.join("  |  ", role, name, labels.get("cityPrefix") + " " + city);
            List<String> infoLines = wrapText(info, 8.5f, halfContentWidth - 12);
            contentStream.beginText(); contentStream.setFont(FONT, 8.5f); contentStream.setLeading(11);
            contentStream.newLineAtOffset(signatureX, cursorY);
            for (String line : infoLines) { contentStream.showText(line); contentStream.newLine(); }
            contentStream.endText();
            // the signature sits on its line: room for it between the name and the line
            float signatureLineY = cursorY - infoLines.size() * 11 - 4 - SIGNATURE_HEIGHT;
            contentStream.setStrokingColor(0.74f, 0.74f, 0.74f); contentStream.setLineWidth(0.5f);
            contentStream.moveTo(signatureX, signatureLineY); contentStream.lineTo(signatureX + halfContentWidth - 20, signatureLineY); contentStream.stroke();
            images.drawSignatureImage(contentStream, doc, sig.get("signature"), signatureX, signatureLineY, halfContentWidth - 20, SIGNATURE_HEIGHT);
            if (index % 2 == 1) cursorY -= blockHeight;
        }
        contentStream.close();
    }

    private void drawFooter(PDDocument doc, List<PDPage> pages, PdfLabels labels) throws IOException {
        for (int i = 0; i < pages.size(); i++) {
            PDPageContentStream footerStream = new PDPageContentStream(doc, pages.get(i), PDPageContentStream.AppendMode.APPEND, true);
            String text = labels.get("page") + " " + (i + 1) + "/" + pages.size();
            footerStream.beginText(); footerStream.setFont(FONT, 7); footerStream.newLineAtOffset((PAGE_W - textWidth(text, 7)) / 2, 20); footerStream.showText(text); footerStream.endText();
            footerStream.close();
        }
    }

    private String circled(int index) {
        return "(" + index + ")";
    }

    private String nullToEmpty(String text) { return text != null ? text : ""; }

    private Map<String, String> singletonMap(String key, String value) {
        Map<String, String> map = new HashMap<>(); map.put(key, value); return map;
    }
}
