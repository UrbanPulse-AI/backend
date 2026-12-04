package com.urbanpulse.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Keeps complaint photos on disk under {@code urbanpulse.uploads.dir}.
 *
 * Only JPEG, PNG and WebP are accepted, and the type is decided from the file's
 * first bytes, never from the name or the browser's Content-Type, so a script
 * renamed to .jpg is rejected. Files get a random UUID name; the original name is
 * not kept. (A cloud deployment would swap this class for object storage such as S3.)
 */
@Component
public class ImageStorage {

    public static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final Pattern STORED_NAME = Pattern.compile("[0-9a-f]{32}\\.(jpg|png|webp)");

    private final Path dir;

    public ImageStorage(@Value("${urbanpulse.uploads.dir:uploads}") String dir) {
        this.dir = Path.of(dir).toAbsolutePath().normalize();
    }

    public record Stored(String name, String contentType, long size) {
    }

    /** Validates and writes the photo; returns its stored name and detected type. */
    public Stored save(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("The photo is empty");
        }
        if (bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("Photos can be at most 5 MB");
        }
        String[] type = detect(bytes);
        if (type == null) {
            throw new IllegalArgumentException("Only JPEG, PNG or WebP photos are accepted");
        }
        String name = UUID.randomUUID().toString().replace("-", "") + "." + type[0];
        try {
            Files.createDirectories(dir);
            Files.write(dir.resolve(name), bytes);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store the photo", e);
        }
        return new Stored(name, type[1], bytes.length);
    }

    /** The photo's bytes, or empty if the name is malformed or the file is gone. */
    public Optional<byte[]> load(String storedName) {
        if (storedName == null || !STORED_NAME.matcher(storedName).matches()) {
            return Optional.empty();
        }
        Path file = dir.resolve(storedName);
        try {
            return Files.exists(file) ? Optional.of(Files.readAllBytes(file)) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    public void delete(String storedName) {
        if (storedName != null && STORED_NAME.matcher(storedName).matches()) {
            try {
                Files.deleteIfExists(dir.resolve(storedName));
            } catch (IOException ignored) {
                // Best effort: an orphaned file is harmless.
            }
        }
    }

    /** {extension, content type} from magic bytes, or null when not an accepted image. */
    static String[] detect(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return new String[]{"jpg", "image/jpeg"};
        }
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'
                && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) {
            return new String[]{"png", "image/png"};
        }
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return new String[]{"webp", "image/webp"};
        }
        return null;
    }
}
