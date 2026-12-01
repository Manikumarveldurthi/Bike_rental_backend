package com.business.bikerental.notification;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the provider's raw error into a plain sentence that says what to fix. The text lands in
 * Admin -> Notifications (last_error) and in the backend log, so the owner never has to decode HTTP bodies.
 * The raw body is kept after the hint for support.
 */
final class ProviderErrors {
    private static final Pattern CODE = Pattern.compile("\"code\"\\s*:\\s*(\\d+)");

    private ProviderErrors() {}

    static String resend(String raw) {
        String r = raw == null ? "" : raw;
        if (r.contains("testing emails to your own email address")) {
            return "Resend test mode: onboarding@resend.dev can only email the Resend account owner. Either verify a domain at "
                    + "resend.com/domains and set EMAIL_FROM to an address on it, or set SMTP_USERNAME/SMTP_PASSWORD to send through Gmail. | " + shorten(r);
        }
        if (r.contains("domain is not verified")) {
            return "Resend rejected the sender: EMAIL_FROM must use a domain verified in Resend (a gmail.com address is not allowed). | " + shorten(r);
        }
        if (r.startsWith("HTTP 401") || r.contains("API key is invalid")) {
            return "Resend rejected the API key: check RESEND_API_KEY. | " + shorten(r);
        }
        return r;
    }
    
    static String brevo(String raw) {
        String r = raw == null ? "" : raw;
        String lower = r.toLowerCase();
        if (r.startsWith("HTTP 401") || lower.contains("key not found") || lower.contains("unauthorized")) {
            return "Brevo rejected the API key: check BREVO_API_KEY (it must be an API key starting with xkeysib-, not an SMTP key). | " + shorten(r);
        }
        if (lower.contains("sender") && (lower.contains("not valid") || lower.contains("invalid") || lower.contains("not verified"))) {
            return "Brevo does not accept this sender: BREVO_SENDER_EMAIL must be an address you verified under Brevo > Senders. | " + shorten(r);
        }
        if (lower.contains("not enabled") || lower.contains("account is not activated") || lower.contains("permission")) {
            return "Brevo has not activated sending for this account yet: finish the account validation in Brevo. | " + shorten(r);
        }
        return r;
    }

    static String whatsapp(String raw) {
        String r = raw == null ? "" : raw;
        Matcher m = CODE.matcher(r);
        int code = m.find() ? Integer.parseInt(m.group(1)) : -1;
        String hint = switch (code) {
            case 190, 102 -> "WhatsApp access token is expired or invalid. Tokens from Meta's API Setup page last only 24 hours: create a permanent System User token and set WHATSAPP_ACCESS_TOKEN.";
            case 132001 -> "WhatsApp template not found for this name/language. Check the template name and make sure WHATSAPP_TEMPLATE_LANGUAGE (en vs en_US) matches the approved template.";
            case 132000 -> "WhatsApp template variable count does not match. The approved template must have exactly the variables listed in docs/WHATSAPP_TEMPLATES.md.";
            case 132012 -> "WhatsApp template parameter format mismatch (for the invoice template the header must be of type DOCUMENT).";
            case 132015, 132016 -> "WhatsApp template is paused or disabled in WhatsApp Manager.";
            case 131030 -> "WhatsApp recipient is not on the allowed list. With Meta's test number, add this phone under API Setup > To; or use a real registered business number.";
            case 131026 -> "This phone number is not reachable on WhatsApp.";
            case 131042 -> "WhatsApp Business account has a payment problem: add a payment method in Meta Business settings.";
            case 100 -> "WhatsApp rejected the request (invalid parameter). Check WHATSAPP_PHONE_NUMBER_ID and the template setup.";
            case 20003 -> "Twilio rejected the credentials: check TWILIO_ACCOUNT_SID and TWILIO_AUTH_TOKEN.";
            case 63015 -> "This phone has not joined the Twilio sandbox. From that WhatsApp, send 'join <your-code>' to +1 415 523 8886.";
            case 63016 -> "Outside the 24-hour window: that phone must message the sandbox first (or use an approved template).";
            case 21211, 21614 -> "Twilio says the phone number is invalid or not WhatsApp-capable.";
            default -> r.startsWith("HTTP 401") ? "WhatsApp access token is expired or invalid: set a fresh WHATSAPP_ACCESS_TOKEN." : null;
        };
        return hint == null ? r : hint + " | " + shorten(r);
    }

    private static String shorten(String s) { return s.substring(0, Math.min(200, s.length())); }
}
