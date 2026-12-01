package com.business.bikerental.notification;

import com.fasterxml.jackson.databind.JsonNode;

import com.fasterxml.jackson.databind.ObjectMapper;


import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.stream.Collectors;

/** Tiny HTTP helper that maps outcomes to retry semantics. Request bodies are never logged. */
final class JsonHttp {
    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private JsonHttp() {}

    static JsonNode post(ObjectMapper mapper, String url, String bearer, Object body) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + bearer).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body))).build();
        return handle(mapper, CLIENT.send(req, HttpResponse.BodyHandlers.ofString()));
    }
    
    static JsonNode postWithHeader(ObjectMapper mapper, String url, String headerName, String headerValue, Object body) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                .header(headerName, headerValue).header("Content-Type", "application/json").header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body))).build();
        return handle(mapper, CLIENT.send(req, HttpResponse.BodyHandlers.ofString()));
    }

    /** multipart/form-data upload (WhatsApp media). The caller builds the body bytes with the same boundary. */
    static JsonNode postMultipart(ObjectMapper mapper, String url, String bearer, String boundary, byte[] body) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + bearer).header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
        return handle(mapper, CLIENT.send(req, HttpResponse.BodyHandlers.ofString()));
    }

    private static JsonNode handle(ObjectMapper mapper, HttpResponse<String> res) throws Exception {
        int code = res.statusCode();
        if (code / 100 == 2) return mapper.readTree(res.body());
        // 4xx (except 408/429) = our request is wrong; retrying will not help. 5xx/429 = provider trouble; retry.
        if (code / 100 == 4 && code != 408 && code != 429) {
            throw new NotificationChannel.PermanentFailure("HTTP " + code + " " + abbreviate(res.body()));
        }
        throw new IllegalStateException("HTTP " + code + " " + abbreviate(res.body()));
    }

    static String abbreviate(String s) {
        if (s == null) return "";
        String flat = s.replaceAll("\\s+", " ").trim();
        return flat.substring(0, Math.min(300, flat.length()));
    }
    
    static JsonNode postForm(ObjectMapper mapper, String url, String user, String pass, Map<String, String> form) throws Exception {
        String body = form.entrySet().stream()
            .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
            .collect(Collectors.joining("&"));
        String basic = Base64.getEncoder().encodeToString((user + ":" + pass).getBytes(StandardCharsets.UTF_8));
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
            .header("Authorization", "Basic " + basic).header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return handle(mapper, CLIENT.send(req, HttpResponse.BodyHandlers.ofString()));
    }
}
