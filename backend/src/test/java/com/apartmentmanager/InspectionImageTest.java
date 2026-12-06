package com.apartmentmanager;

import com.apartmentmanager.model.Apartment;
import com.apartmentmanager.model.HandoverProtocol;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFStreamEngine;
import org.apache.pdfbox.contentstream.operator.DrawObject;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.contentstream.operator.state.Concatenate;
import org.apache.pdfbox.contentstream.operator.state.Restore;
import org.apache.pdfbox.contentstream.operator.state.Save;
import org.apache.pdfbox.contentstream.operator.state.SetMatrix;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.util.Matrix;
import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import static org.junit.jupiter.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Row photos, and where the photos and signatures are drawn in the PDF (InspectionImageService). */
class InspectionImageTest extends AbstractIntegrationTest {

    /** Where the pictures of one PDF page are drawn: {left, top, width, height} in points. */
    private static List<float[]> imageBoxes(org.apache.pdfbox.pdmodel.PDPage page) throws Exception {
        List<float[]> boxes = new ArrayList<>();
        PDFStreamEngine engine = new PDFStreamEngine() {
            @Override
            protected void processOperator(Operator operator, List<COSBase> operands) throws java.io.IOException {
                if ("Do".equals(operator.getName())) {
                    PDXObject xobject = getResources().getXObject((COSName) operands.get(0));
                    if (xobject instanceof PDImageXObject) {
                        Matrix m = getGraphicsState().getCurrentTransformationMatrix();
                        boxes.add(new float[]{m.getTranslateX(), m.getTranslateY() + m.getScalingFactorY(), m.getScalingFactorX(), m.getScalingFactorY()});
                    }
                } else {
                    super.processOperator(operator, operands);
                }
            }
        };
        engine.addOperator(new Concatenate(engine));
        engine.addOperator(new DrawObject(engine));
        engine.addOperator(new Save(engine));
        engine.addOperator(new Restore(engine));
        engine.addOperator(new SetMatrix(engine));
        engine.processPage(page);
        return boxes;
    }

    private static byte[] png(int width, int height) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    @Test
    void deleteRowPhoto_stillWorks() throws Exception {
        Apartment apt = createApartment("Inspection Photo Apt");
        String body = jsonResource("inspections/full-inspection.json")
                .formatted(jsonResource("inspections/confirmations.json"), jsonResource("inspections/signatures.json"));
        String json = mockMvc.perform(post("/api/apartments/" + apt.getId() + "/inspections")
                        .header("Authorization", bearer("owner"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long rowId = objectMapper.readTree(json).get("sections").get(0).get("rows").get(0).get("id").asLong();

        byte[] png = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13};
        String photoJson = mockMvc.perform(multipart("/api/inspections/rows/" + rowId + "/photos")
                        .file(new org.springframework.mock.web.MockMultipartFile("file", "row.png", "image/png", png))
                        .header("Authorization", bearer("owner")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long photoId = objectMapper.readTree(photoJson).get("id").asLong();

        mockMvc.perform(delete("/api/inspections/photos/" + photoId)
                        .header("Authorization", bearer("owner")))
                .andExpect(status().isNoContent());
    }

    @Test
    void generatePdf_photoIndexPutsTwoPhotosSideBySide() throws Exception {
        Apartment apt = createApartment("Photo Layout Apt");
        String body = jsonResource("inspections/full-inspection.json")
                .formatted(jsonResource("inspections/confirmations.json"), jsonResource("inspections/signatures.json"));
        String json = mockMvc.perform(post("/api/apartments/" + apt.getId() + "/inspections")
                        .header("Authorization", bearer("owner"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode sections = objectMapper.readTree(json).get("sections");
        long[] rowIds = {
                sections.get(0).get("rows").get(0).get("id").asLong(),
                sections.get(0).get("rows").get(1).get("id").asLong(),
                sections.get(1).get("rows").get(0).get("id").asLong()};
        byte[][] photos = {png(300, 400), png(300, 400), png(400, 300)}; // two portrait photos and a landscape one
        for (int i = 0; i < rowIds.length; i++) {
            mockMvc.perform(multipart("/api/inspections/rows/" + rowIds[i] + "/photos")
                            .file(new org.springframework.mock.web.MockMultipartFile("file", "row" + i + ".png", "image/png", photos[i]))
                            .header("Authorization", bearer("owner")))
                    .andExpect(status().isOk());
        }
        entityManager.flush();
        entityManager.clear(); // the rows must be reloaded with their new photos
        Long inspectionId = objectMapper.readTree(json).get("id").asLong();
        mockMvc.perform(post("/api/inspections/" + inspectionId + "/generate").header("Authorization", bearer("owner")))
                .andExpect(status().isOk());

        HandoverProtocol protocol = protocolRepository.findByApartmentId(apt.getId()).get(0);
        byte[] pdfBytes = mockMvc.perform(get("/api/apartments/protocols/" + protocol.getFileName())
                        .header("Authorization", bearer("owner")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            assertEquals(2, doc.getNumberOfPages(), "the protocol page plus ONE photo page: three photos no longer need a page each");
            List<float[]> boxes = imageBoxes(doc.getPage(1));
            assertEquals(3, boxes.size());
            float[] first = boxes.get(0), second = boxes.get(1), third = boxes.get(2);
            float page = doc.getPage(1).getMediaBox().getWidth();
            float half = (page - 90f - 14f) / 2f; // content width (45 pt margins) minus the gap, shared by two columns

            assertTrue(first[2] <= half + 0.5f && second[2] <= half + 0.5f, "each photo is at most half the page wide");
            assertEquals(first[1], second[1], 0.5f, "photos 1 and 2 start at the same height: same row");
            assertTrue(second[0] >= first[0] + first[2], "photo 2 is to the right of photo 1");
            assertTrue(third[1] < Math.min(first[1] - first[3], second[1] - second[3]), "photo 3 starts a new row below");
        }
    }

    @Test
    void generatePdf_signaturesAreDrawnLargeEnoughToRead() throws Exception {
        Apartment apt = createApartment("Signature Size Apt");
        String body = jsonResource("inspections/full-inspection.json")
                .formatted(jsonResource("inspections/confirmations.json"), jsonResource("inspections/signatures.json"));
        String json = mockMvc.perform(post("/api/apartments/" + apt.getId() + "/inspections")
                        .header("Authorization", bearer("owner"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Long inspectionId = objectMapper.readTree(json).get("id").asLong();
        mockMvc.perform(post("/api/inspections/" + inspectionId + "/generate").header("Authorization", bearer("owner")))
                .andExpect(status().isOk());

        HandoverProtocol protocol = protocolRepository.findByApartmentId(apt.getId()).get(0);
        byte[] pdfBytes = mockMvc.perform(get("/api/apartments/protocols/" + protocol.getFileName())
                        .header("Authorization", bearer("owner")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            List<float[]> boxes = imageBoxes(doc.getPage(0));
            assertEquals(1, boxes.size(), "the signature of the fixture is embedded as a picture on the protocol page");
            for (float[] box : boxes) {
                assertTrue(box[3] >= 65f, "a signature is at least 65 pt tall, not a tiny stamp");
            }
        }
    }
}
