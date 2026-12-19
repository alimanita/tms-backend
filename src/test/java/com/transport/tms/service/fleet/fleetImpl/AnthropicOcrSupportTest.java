package com.transport.tms.service.fleet.fleetImpl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.transport.tms.service.fleet.ImageCompressionUtil;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.*;

class AnthropicOcrSupportTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void parseDateString_enforcesEuropeanDayFirst() {
        assertEquals(LocalDate.of(2026, 12, 11), AnthropicOcrSupport.parseDateString("11/12/2026"));
        assertEquals(LocalDate.of(2026, 11, 12), AnthropicOcrSupport.parseDateString("12/11/2026"));
        assertEquals(LocalDate.of(2026, 12, 7), AnthropicOcrSupport.parseDateString("07/12/2026"));
        assertEquals(LocalDate.of(2026, 9, 4), AnthropicOcrSupport.parseDateString("04.09.26"));
        assertEquals(LocalDate.of(2026, 12, 7), AnthropicOcrSupport.parseDateString("Date:07/12/2026 22:11"));
        assertEquals(LocalDate.of(2026, 12, 7), AnthropicOcrSupport.parseDateString("2026-12-07"));
        assertEquals(LocalDate.of(2026, 11, 12), AnthropicOcrSupport.parseDateString("12 nov. 2026"));
        assertEquals(LocalDate.of(2026, 12, 11), AnthropicOcrSupport.parseDateString("11 dic 2026"));
        assertNull(AnthropicOcrSupport.parseDateString("Non Rilevabile"));
        assertNull(AnthropicOcrSupport.parseDateString("null"));
    }

    @Test
    void rotationForTopEdge_mapsAllDirections() {
        assertEquals(0, AnthropicOcrSupport.rotationForTopEdge("TOP"));
        assertEquals(270, AnthropicOcrSupport.rotationForTopEdge("RIGHT"));
        assertEquals(90, AnthropicOcrSupport.rotationForTopEdge("LEFT"));
        assertEquals(180, AnthropicOcrSupport.rotationForTopEdge("BOTTOM"));
        assertEquals(0, AnthropicOcrSupport.rotationForTopEdge(null));
    }

    @Test
    void parseTimeString_handlesCommonFormats() {
        assertEquals(LocalTime.of(19, 59), AnthropicOcrSupport.parseTimeString("19:59"));
        assertEquals(LocalTime.of(22, 11), AnthropicOcrSupport.parseTimeString("22:11:00"));
        assertEquals(LocalTime.of(8, 5), AnthropicOcrSupport.parseTimeString("8h05"));
        assertEquals(LocalTime.MIDNIGHT, AnthropicOcrSupport.parseTimeString(null));
    }

    @Test
    void jsonHelpers_handleNullsAndCommas() throws Exception {
        JsonNode node = objectMapper.readTree("{\"a\": \"3,40 €\", \"b\": null, \"c\": \"null\", \"d\": \"  \"}");
        assertEquals(new BigDecimal("3.40"), AnthropicOcrSupport.getBigDecimalNode(node, "a"));
        assertNull(AnthropicOcrSupport.getBigDecimalNode(node, "b"));
        assertNull(AnthropicOcrSupport.getTextNode(node, "c"));
        assertNull(AnthropicOcrSupport.getTextNode(node, "d"));
    }

    @Test
    void imageRotationAndEnhancement_preserveValidJpegAndSwapDimensions() throws Exception {
        BufferedImage img = new BufferedImage(800, 400, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 800, 400);
        g.setColor(Color.BLACK);
        g.drawString("11/12/2026", 100, 200);
        g.dispose();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", baos);
        byte[] raw = baos.toByteArray();

        byte[] prepared = ImageCompressionUtil.prepareForOcr(raw);
        assertNotNull(prepared);
        assertTrue(prepared.length > 0);

        byte[] rotated270 = ImageCompressionUtil.rotateForOcr(prepared, 270);
        BufferedImage rotatedImg = ImageIO.read(new ByteArrayInputStream(rotated270));
        assertNotNull(rotatedImg);
        assertTrue(rotatedImg.getHeight() > rotatedImg.getWidth());

        byte[] enhanced = ImageCompressionUtil.enhanceForOcr(rotated270);
        BufferedImage enhancedImg = ImageIO.read(new ByteArrayInputStream(enhanced));
        assertNotNull(enhancedImg);
        assertEquals(rotatedImg.getWidth(), enhancedImg.getWidth());
        assertEquals(rotatedImg.getHeight(), enhancedImg.getHeight());
    }
}
