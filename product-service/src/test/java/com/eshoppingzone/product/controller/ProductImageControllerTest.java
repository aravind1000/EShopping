package com.eshoppingzone.product.controller;

import com.eshoppingzone.product.config.SecurityConfig;
import com.eshoppingzone.product.exception.GlobalExceptionHandler;
import com.eshoppingzone.product.security.JwtUtils;
import com.eshoppingzone.product.service.ProductImageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = ProductImageController.class, properties = {
        "spring.cloud.config.enabled=false", "spring.config.import="
})
@Import({ProductImageService.class, SecurityConfig.class})
@ContextConfiguration(classes = {ProductImageController.class, GlobalExceptionHandler.class})
class ProductImageControllerTest {
    @TempDir
    static Path images;

    @DynamicPropertySource
    static void configureImages(DynamicPropertyRegistry properties) {
        properties.add("app.product-images.directory", () -> images.toString());
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ProductImageService imageService;
    @MockBean JwtUtils jwtUtils;

    @ParameterizedTest
    @ValueSource(strings = {"MERCHANT", "ADMIN"})
    void authorizedUploadPersistsAndCanBeReadWithoutAuthentication(String role) throws Exception {
        byte[] png = image("png");
        String result = mvc.perform(multipart("/api/v1/products/images")
                        .file(new MockMultipartFile("file", "../../not-trusted.jpg", "text/plain", png))
                        .with(user("uploader").roles(role)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.url").value(org.hamcrest.Matchers.matchesPattern(
                        "/api/v1/products/images/[0-9a-f-]{36}\\.png")))
                .andReturn().getResponse().getContentAsString();
        var uploaded = json.readTree(result);
        String url = uploaded.get("url").asText();
        assertEquals(uploaded.get("public_id").asText() + ".png", Path.of(url).getFileName().toString());
        assertArrayEquals(png, Files.readAllBytes(images.resolve(Path.of(url).getFileName())));

        mvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("immutable")))
                .andExpect(content().bytes(png));
    }

    @ParameterizedTest
    @ValueSource(strings = {"jpg", "gif"})
    void supportsJpegAndGifUsingDetectedContentType(String format) throws Exception {
        String result = mvc.perform(multipart("/api/v1/products/images")
                        .file(new MockMultipartFile("file", "image", "application/octet-stream", image(format)))
                        .with(user("merchant").roles("MERCHANT")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String url = json.readTree(result).get("url").asText();
        assertTrue(url.endsWith("." + format));
        mvc.perform(get(url)).andExpect(status().isOk())
                .andExpect(content().contentType(format.equals("jpg") ? "image/jpeg" : "image/gif"));
    }

    @Test
    void anonymousAndCustomerCannotUpload() throws Exception {
        var file = new MockMultipartFile("file", "image.png", "image/png", image("png"));
        mvc.perform(multipart("/api/v1/products/images").file(file)).andExpect(status().isForbidden());
        mvc.perform(multipart("/api/v1/products/images").file(file).with(user("customer").roles("CUSTOMER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsFakeEmptyMissingAndUnsupportedImages() throws Exception {
        mvc.perform(multipart("/api/v1/products/images")
                        .file(new MockMultipartFile("file", "fake.png", "image/png", "<script>bad</script>".getBytes()))
                        .with(user("merchant").roles("MERCHANT")))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/v1/products/images")
                        .file(new MockMultipartFile("file", new byte[0])).with(user("merchant").roles("MERCHANT")))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/v1/products/images").with(user("merchant").roles("MERCHANT")))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/v1/products/images")
                        .file(new MockMultipartFile("file", "image.png", "image/png", image("bmp")))
                        .with(user("merchant").roles("MERCHANT")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsOversizedFilesWithPayloadTooLarge() throws Exception {
        mvc.perform(multipart("/api/v1/products/images")
                        .file(new MockMultipartFile("file", "image.png", "image/png", new byte[ProductImageService.MAX_BYTES + 1]))
                        .with(user("merchant").roles("MERCHANT")))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.error").value("IMAGE_TOO_LARGE"));
    }

    @Test
    void rejectsDecompressionBombDimensionsBeforeDecoding() throws Exception {
        byte[] png = image("png");
        ByteBuffer.wrap(png, 16, 8).putInt(5000).putInt(5000);
        CRC32 crc = new CRC32();
        crc.update(png, 12, 17);
        ByteBuffer.wrap(png, 29, 4).putInt((int) crc.getValue());
        mvc.perform(multipart("/api/v1/products/images")
                        .file(new MockMultipartFile("file", "image.png", "image/png", png))
                        .with(user("merchant").roles("MERCHANT")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("16 million")));
    }

    @Test
    void rejectsTruncatedImageWithoutWritingIt() throws Exception {
        byte[] png = java.util.Arrays.copyOf(image("png"), 40);
        mvc.perform(multipart("/api/v1/products/images")
                        .file(new MockMultipartFile("file", "image.png", "image/png", png))
                        .with(user("merchant").roles("MERCHANT")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void missingAndNonOpaqueNamesAreNotServed() throws Exception {
        mvc.perform(get("/api/v1/products/images/00000000-0000-0000-0000-000000000000.png"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/products/images/arbitrary.png")).andExpect(status().isNotFound());
        assertThrows(com.eshoppingzone.product.exception.ResourceNotFoundException.class,
                () -> imageService.get("../../application.properties"));
    }

    private byte[] image(String format) throws Exception {
        var output = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(2, 3, BufferedImage.TYPE_INT_RGB), format, output));
        return output.toByteArray();
    }
}
