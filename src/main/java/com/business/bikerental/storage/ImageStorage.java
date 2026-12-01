package com.business.bikerental.storage;

import com.business.bikerental.common.exception.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public class ImageStorage {
    public static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final String URL_PREFIX = "/uploads/";
    private static final Pattern STORED_NAME = Pattern.compile("^[0-9a-f-]{36}\\.(jpg|png|webp)$");
    private static final Pattern CLOUD_URL = Pattern.compile("^https://res\\.cloudinary\\.com/[^/]+/image/upload/(?:v\\d+/)?(.+)\\.(?:jpg|png|webp)$");
    private static final Logger log = LoggerFactory.getLogger(ImageStorage.class);
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Path dir;
    private final String cloudName;
    private final String apiKey;
    private final String apiSecret;
    private final String folder;

    public ImageStorage(@Value("${app.storage.dir:./uploads}") String directory,
                        @Value("${app.cloudinary.cloud-name:}") String cloudName,
                        @Value("${app.cloudinary.api-key:}") String apiKey,
                        @Value("${app.cloudinary.api-secret:}") String apiSecret,
                        @Value("${app.cloudinary.folder:pondy-rides}") String folder) throws IOException {
        this.dir = Path.of(directory).toAbsolutePath().normalize();
        Files.createDirectories(dir);
        this.cloudName = cloudName == null ? "" : cloudName.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.apiSecret = apiSecret == null ? "" : apiSecret.trim();
        this.folder = (folder == null || folder.isBlank()) ? "pondy-rides" : folder.trim();
        log.info("Image storage: {}", cloudinaryEnabled() ? "Cloudinary (cloud " + this.cloudName + ")" : "local disk " + dir);
    }

    public Path directory() { return dir; }

    private boolean cloudinaryEnabled() { return !cloudName.isEmpty() && !apiKey.isEmpty() && !apiSecret.isEmpty(); }

    public String save(MultipartFile file) {
        if (file == null || file.isEmpty()) throw bad("EMPTY_FILE", "Choose an image to upload");
        if (file.getSize() > MAX_BYTES) throw bad("FILE_TOO_LARGE", "Image must be 5 MB or smaller");
        try {
            byte[] data = file.getBytes();
            String ext = ImageSniffer.detectExtension(data)
                    .orElseThrow(() -> bad("UNSUPPORTED_IMAGE", "Only JPEG, PNG or WebP images are allowed"));
            if (cloudinaryEnabled()) return uploadToCloudinary(data, ext);
            String name = UUID.randomUUID() + "." + ext;
            Files.write(dir.resolve(name), data, StandardOpenOption.CREATE_NEW);
            return URL_PREFIX + name;
        } catch (IOException e) {
            log.error("Could not store upload", e);
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "Could not save the image. Please try again.");
        }
    }

    public void delete(String url) {
        if (url == null) return;
        if (url.startsWith("https://res.cloudinary.com/")) {
            deleteFromCloudinary(url);
            return;
        }
        if (!url.startsWith(URL_PREFIX)) return;
        String name = url.substring(URL_PREFIX.length());
        if (!STORED_NAME.matcher(name).matches()) return;
        try {
            Files.deleteIfExists(dir.resolve(name));
        } catch (IOException e) {
            log.warn("Could not delete {}", name, e);
        }
    }

    private String uploadToCloudinary(byte[] data, String ext) {
        String publicId = folder + "/" + UUID.randomUUID();
        String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
        String signature = sign("public_id=" + publicId + "&timestamp=" + timestamp);
        String boundary = "----pondy" + UUID.randomUUID().toString().replace("-", "");
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(data.length + 1024);
            field(out, boundary, "api_key", apiKey);
            field(out, boundary, "timestamp", timestamp);
            field(out, boundary, "public_id", publicId);
            field(out, boundary, "signature", signature);
            String mime = ext.equals("jpg") ? "image/jpeg" : "image/" + ext;
            out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"upload." + ext + "\"\r\nContent-Type: " + mime + "\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            out.write(data);
            out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

            HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.cloudinary.com/v1_1/" + cloudName + "/image/upload"))
                    .timeout(Duration.ofSeconds(40))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build();
            HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) {
                log.error("Cloudinary upload failed: HTTP {} {}", res.statusCode(), abbreviate(res.body()));
                throw new ApiException(HttpStatus.BAD_GATEWAY, "STORAGE_ERROR", "Could not upload the image. Please try again.");
            }
            String url = JSON.readTree(res.body()).path("secure_url").asText("");
            if (url.isEmpty()) {
                log.error("Cloudinary upload returned no secure_url: {}", abbreviate(res.body()));
                throw new ApiException(HttpStatus.BAD_GATEWAY, "STORAGE_ERROR", "Could not upload the image. Please try again.");
            }
            return url;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(HttpStatus.BAD_GATEWAY, "STORAGE_ERROR", "Could not upload the image. Please try again.");
        } catch (IOException e) {
            log.error("Cloudinary upload error", e);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "STORAGE_ERROR", "Could not upload the image. Please try again.");
        }
    }

    private void deleteFromCloudinary(String url) {
        if (!cloudinaryEnabled()) return;
        Matcher m = CLOUD_URL.matcher(url);
        if (!m.matches()) return;
        String publicId = m.group(1);
        String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
        String body = "public_id=" + URLEncoder.encode(publicId, StandardCharsets.UTF_8)
                + "&timestamp=" + timestamp + "&api_key=" + URLEncoder.encode(apiKey, StandardCharsets.UTF_8)
                + "&signature=" + sign("public_id=" + publicId + "&timestamp=" + timestamp);
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.cloudinary.com/v1_1/" + cloudName + "/image/destroy"))
                    .timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) log.warn("Cloudinary delete failed: HTTP {} {}", res.statusCode(), abbreviate(res.body()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            log.warn("Cloudinary delete error", e);
        }
    }

    String sign(String sortedParams) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest((sortedParams + apiSecret).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void field(ByteArrayOutputStream out, String boundary, String name, String value) throws IOException {
        out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n").getBytes(StandardCharsets.UTF_8));
    }

    private static String abbreviate(String s) {
        if (s == null) return "";
        String flat = s.replaceAll("\\s+", " ").trim();
        return flat.substring(0, Math.min(300, flat.length()));
    }

    private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.BAD_REQUEST, code, msg); }
}