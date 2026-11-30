package com.business.bikerental.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Credentials come only from environment variables. Blank => payments report "not configured" (never silently fake). */
@ConfigurationProperties(prefix = "app.razorpay")
public record RazorpayProperties(String keyId, String keySecret, String webhookSecret) {
    public boolean configured() {
        return keyId != null && !keyId.isBlank() && keySecret != null && !keySecret.isBlank();
    }
}
