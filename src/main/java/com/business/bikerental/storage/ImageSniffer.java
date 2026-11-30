package com.business.bikerental.storage;

import java.util.Optional;

/**
 * Decides what an uploaded file REALLY is from its first bytes, never from its name or the browser-supplied content type.
 * Only JPEG, PNG and WebP are accepted. SVG/HTML/PDF/scripts are rejected, which also closes the stored-XSS route.
 */
public final class ImageSniffer {
    private ImageSniffer() {}

    /** @return "jpg", "png" or "webp"; empty if the bytes are not one of those. */
    public static Optional<String> detectExtension(byte[] d) {
        if (d == null || d.length < 12) return Optional.empty();
        if ((d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF) return Optional.of("jpg");
        if ((d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G' && d[4] == 0x0D && d[5] == 0x0A && d[6] == 0x1A && d[7] == 0x0A) {
            return Optional.of("png");
        }
        if (d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F' && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P') {
            return Optional.of("webp");
        }
        return Optional.empty();
    }
}
