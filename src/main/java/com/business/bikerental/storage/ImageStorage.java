package com.business.bikerental.storage;

import com.business.bikerental.common.exception.ApiException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * Local-disk image store (dev and single-host production: mount the directory as a volume and back it up).
 * Files are named with random UUIDs (the user's file name is never used), so there is no path traversal and no overwrite.
 * Swap this class for an S3/R2 implementation when you move to object storage; callers only see URL strings.
 */
@Component
public class ImageStorage {
    public static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final String URL_PREFIX = "/uploads/";
    private static final Pattern STORED_NAME = Pattern.compile("^[0-9a-f-]{36}\\.(jpg|png|webp)$");
    private static final Logger log = LoggerFactory.getLogger(ImageStorage.class);

    private final Path dir;

    public ImageStorage(@Value("${app.storage.dir:./uploads}") String directory) throws IOException {
        this.dir = Path.of(directory).toAbsolutePath().normalize();
        Files.createDirectories(dir);
    }

    public Path directory() { return dir; }

    /** @return the public URL path, e.g. /uploads/3f2a...-....jpg */
    public String save(MultipartFile file) {
        if (file == null || file.isEmpty()) throw bad("EMPTY_FILE", "Choose an image to upload");
        if (file.getSize() > MAX_BYTES) throw bad("FILE_TOO_LARGE", "Image must be 5 MB or smaller");
        try {
            byte[] data = file.getBytes();
            String ext = ImageSniffer.detectExtension(data)
                    .orElseThrow(() -> bad("UNSUPPORTED_IMAGE", "Only JPEG, PNG or WebP images are allowed"));
            String name = UUID.randomUUID() + "." + ext;
            Files.write(dir.resolve(name), data, StandardOpenOption.CREATE_NEW);
            return URL_PREFIX + name;
        } catch (IOException e) {
            log.error("Could not store upload", e);
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "Could not save the image. Please try again.");
        }
    }

    public void delete(String url) {
        if (url == null || !url.startsWith(URL_PREFIX)) return;
        String name = url.substring(URL_PREFIX.length());
        if (!STORED_NAME.matcher(name).matches()) return;           // only ever delete files this class created
        try {
            Files.deleteIfExists(dir.resolve(name));
        } catch (IOException e) {
            log.warn("Could not delete {}", name, e);
        }
    }

    private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.BAD_REQUEST, code, msg); }
}
