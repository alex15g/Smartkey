package com.smartkey.cabin.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Iterator;
import java.util.UUID;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.NotFoundException;

@Component
public class LocalCabinPhotoStorage {

    public static final long MAX_FILE_SIZE = 5 * 1024 * 1024;
    public static final int MAX_IMAGE_WIDTH = 8000;
    public static final int MAX_IMAGE_HEIGHT = 8000;
    public static final long MAX_IMAGE_PIXELS = 20_000_000L;

    private final Path root;

    public LocalCabinPhotoStorage(@Value("${smartkey.media.storage-path:./.smartkey-uploads}") String storagePath) {
        this.root = Path.of(storagePath).toAbsolutePath().normalize();
    }

    public StoredPhoto store(MultipartFile file) {
        try {
            if (file.isEmpty() || file.getSize() > MAX_FILE_SIZE) {
                throw new BusinessRuleException("image must be between 1 byte and 5 MB");
            }
            byte[] content = file.getBytes();
            String type = imageType(content);
            String extension = "image/png".equals(type) ? ".png" : ".jpg";
            String storageKey = UUID.randomUUID() + extension;
            Path destination = safePath(storageKey);
            Files.createDirectories(root);
            Files.write(destination, content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            return new StoredPhoto(storageKey, type, content.length);
        } catch (IOException ex) {
            throw new BusinessRuleException("image could not be stored");
        }
    }

    public byte[] read(String storageKey) {
        try {
            return Files.readAllBytes(safePath(storageKey));
        } catch (IOException ex) {
            throw new NotFoundException("image not found");
        }
    }

    public void delete(String storageKey) {
        try {
            Files.deleteIfExists(safePath(storageKey));
        } catch (IOException ex) {
            throw new IllegalStateException("image could not be deleted", ex);
        }
    }

    private String imageType(byte[] content) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(content))) {
            if (input == null) throw new BusinessRuleException("only JPEG and PNG images are supported");
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new BusinessRuleException("only JPEG and PNG images are supported");
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > MAX_IMAGE_WIDTH || height > MAX_IMAGE_HEIGHT
                        || (long) width * height > MAX_IMAGE_PIXELS) {
                    throw new BusinessRuleException("image dimensions exceed the supported limit");
                }
                BufferedImage image = reader.read(0);
                String format = reader.getFormatName();
                if (image == null) throw new BusinessRuleException("image content is invalid");
                if ("png".equalsIgnoreCase(format)) return "image/png";
                if ("jpeg".equalsIgnoreCase(format) || "jpg".equalsIgnoreCase(format)) return "image/jpeg";
                throw new BusinessRuleException("only JPEG and PNG images are supported");
            } finally {
                reader.dispose();
            }
        }
    }

    private Path safePath(String storageKey) {
        if (storageKey == null || !storageKey.matches("[0-9a-fA-F-]{36}\\.(jpg|png)")) {
            throw new BusinessRuleException("image storage key is invalid");
        }
        Path path = root.resolve(storageKey).normalize();
        if (!path.startsWith(root)) throw new BusinessRuleException("image storage path is invalid");
        return path;
    }

    public record StoredPhoto(String storageKey, String contentType, long size) { }
}
