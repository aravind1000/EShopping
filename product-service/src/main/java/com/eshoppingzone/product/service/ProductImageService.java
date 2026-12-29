package com.eshoppingzone.product.service;

import com.eshoppingzone.product.exception.BadRequestException;
import com.eshoppingzone.product.exception.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class ProductImageService {
    public static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final long MAX_PIXELS = 16_000_000L;
    private static final Pattern IMAGE_NAME = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(png|jpg|gif)");
    private final Path directory;

    public ProductImageService(@Value("${app.product-images.directory:../.runtime/product-images}") String directory) {
        this.directory = Path.of(directory).toAbsolutePath().normalize();
    }

    public UploadResult upload(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Choose a PNG, JPEG or GIF image to upload.");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new MaxUploadSizeExceededException(MAX_BYTES);
        }
        byte[] bytes;
        try (InputStream input = file.getInputStream()) {
            bytes = input.readNBytes(MAX_BYTES + 1);
        }
        if (bytes.length > MAX_BYTES) {
            throw new MaxUploadSizeExceededException(MAX_BYTES);
        }
        String extension = validateImage(bytes);
        String publicId = UUID.randomUUID().toString();
        String filename = publicId + "." + extension;
        Files.createDirectories(directory);
        Files.write(directory.resolve(filename), bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        return new UploadResult("/api/v1/products/images/" + filename, publicId);
    }

    public StoredImage get(String filename) throws IOException {
        if (!IMAGE_NAME.matcher(filename).matches()) {
            throw new ResourceNotFoundException("Product image not found.");
        }
        Path image = directory.resolve(filename);
        if (!Files.isRegularFile(image, LinkOption.NOFOLLOW_LINKS)) {
            throw new ResourceNotFoundException("Product image not found.");
        }
        byte[] bytes;
        try (InputStream input = Files.newInputStream(image, LinkOption.NOFOLLOW_LINKS)) {
            bytes = input.readNBytes(MAX_BYTES + 1);
        }
        if (bytes.length == 0 || bytes.length > MAX_BYTES) {
            throw new ResourceNotFoundException("Product image not found.");
        }
        MediaType contentType = filename.endsWith(".png") ? MediaType.IMAGE_PNG
                : filename.endsWith(".jpg") ? MediaType.IMAGE_JPEG : MediaType.IMAGE_GIF;
        return new StoredImage(bytes, contentType);
    }

    private String validateImage(byte[] bytes) {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw invalidImage();
            }
            ImageReader reader = readers.next();
            try {
                String extension = switch (reader.getFormatName().toLowerCase(Locale.ROOT)) {
                    case "png" -> "png";
                    case "jpeg", "jpg" -> "jpg";
                    case "gif" -> "gif";
                    default -> throw invalidImage();
                };
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > MAX_PIXELS) {
                    throw new BadRequestException("Product images must contain no more than 16 million pixels.");
                }
                if (reader.read(0) == null) {
                    throw invalidImage();
                }
                return extension;
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException ex) {
            throw invalidImage();
        }
    }

    private BadRequestException invalidImage() {
        return new BadRequestException("Upload a valid PNG, JPEG or GIF image.");
    }

    public record UploadResult(String url, String public_id) {}
    public record StoredImage(byte[] bytes, MediaType contentType) {}
}
