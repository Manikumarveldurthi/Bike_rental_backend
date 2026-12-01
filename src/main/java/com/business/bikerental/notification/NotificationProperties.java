package com.business.bikerental.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Credentials only from environment variables (or the git-ignored application-local.yml on your own computer).
 * Missing => that channel's rows simply wait in the queue.
 * Email has two routes; if SMTP_USERNAME + SMTP_PASSWORD are set, SMTP (e.g. Gmail) is used, otherwise Resend.
 */
@ConfigurationProperties(prefix = "app.notifications")
public record NotificationProperties(String whatsappPhoneNumberId, String whatsappAccessToken, String whatsappLanguage,
        String whatsappApiVersion,
        String twilioAccountSid, String twilioAuthToken, String twilioWhatsappFrom,   // NEW
        String resendApiKey, String emailFrom,
        String smtpHost, Integer smtpPort, String smtpUsername, String smtpPassword,
        String brevoApiKey, String brevoSenderEmail) {
    static boolean has(String s) { return s != null && !s.isBlank(); }

    /** Graph API version, e.g. "v25.0". Falls back to a current one if blank. */
    public String graphVersion() { return has(whatsappApiVersion) ? whatsappApiVersion.trim() : "v25.0"; }
}
