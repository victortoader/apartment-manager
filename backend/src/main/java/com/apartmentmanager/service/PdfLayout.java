package com.apartmentmanager.service;

import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Page geometry, fonts and text measuring shared by the classes that draw the handover protocol PDF. */
final class PdfLayout {

    static final float PAGE_W = PDRectangle.A4.getWidth();
    static final float PAGE_H = PDRectangle.A4.getHeight();
    static final float MARGIN_TOP = 51f, MARGIN_RIGHT = 45f, MARGIN_BOTTOM = 51f, MARGIN_LEFT = 45f;
    static final float CONTENT_WIDTH = PAGE_W - MARGIN_LEFT - MARGIN_RIGHT;

    /** Height reserved for a signature above its line; big enough that a hairline signature stays readable. */
    static final float SIGNATURE_HEIGHT = 70f;

    static final PDFont FONT = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    static final PDFont FONT_BOLD = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

    private PdfLayout() {}

    static float textWidth(String text, float size) throws IOException {
        if (text == null || text.isEmpty()) return 0;
        return FONT.getStringWidth(text) / 1000f * size;
    }

    static float boldTextWidth(String text, float size) throws IOException {
        if (text == null || text.isEmpty()) return 0;
        return FONT_BOLD.getStringWidth(text) / 1000f * size;
    }

    /** Breaks text into lines that fit maxWidth at the given font size. */
    static List<String> wrapText(String text, float size, float maxWidth) throws IOException {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) return List.of("");
        StringBuilder currentLine = new StringBuilder();
        float lineWidth = 0;
        for (String word : text.split(" ")) {
            float wordWidth = textWidth(word + " ", size);
            if (lineWidth + wordWidth > maxWidth && currentLine.length() > 0) {
                lines.add(currentLine.toString().trim());
                currentLine = new StringBuilder();
                lineWidth = 0;
            }
            currentLine.append(word).append(' ');
            lineWidth += wordWidth;
        }
        if (currentLine.length() > 0) lines.add(currentLine.toString().trim());
        return lines.isEmpty() ? List.of("") : lines;
    }
}
