package com.business.bikerental.notification;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Pure tests (no Spring, no Docker): the message catalogue, its variables and the provider error hints. */
class NotificationMessagesTest {
    /** Everything NotificationService.variablesFor() fills in, plus the account-link variables. Keep in step with it. */
    private static final Set<String> KNOWN = Set.of("reference", "name", "phone", "email", "bike", "pickupDate", "pickupTime", "returnDate",
            "returnTime", "location", "mapsLink", "amount", "payStatus", "city", "documents", "documentsList", "link", "minutes", "refundAmount", "refundPercent", "code");

    @Test
    void everyPlaceholderAndWhatsappParamIsAKnownVariable() {
        for (NotificationType t : NotificationType.values()) {
            if (t.hasEmail()) {
                for (String k : MessageRenderer.placeholdersIn(t.subject() + " " + t.body())) assertTrue(KNOWN.contains(k), t + " uses unknown {" + k + "}");
            }
            for (String k : t.params()) assertTrue(KNOWN.contains(k), t + " WhatsApp param unknown: " + k);
        }
    }

    @Test
    void whatsappCapableTypesHaveATemplateAndParams() {
        // Template body text lives in Meta; here we only guarantee that WhatsApp-capable types name a template and have params.
        for (NotificationType t : NotificationType.values()) {
            if (t.hasWhatsapp()) { assertFalse(t.waTemplate().isBlank()); assertFalse(t.params().isEmpty(), t.toString()); }
        }
    }

    @Test
    void invoiceIsAttachedToTheConfirmationEmailAndSentAsAWhatsappDocument() {
        assertTrue(NotificationType.BOOKING_CONFIRMED.emailInvoice());
        assertTrue(NotificationType.BOOKING_CONFIRMED.hasEmail() && NotificationType.BOOKING_CONFIRMED.hasWhatsapp());
        assertTrue(NotificationType.BOOKING_INVOICE.waInvoiceHeader());
        assertFalse(NotificationType.BOOKING_INVOICE.hasEmail(), "invoice email is the attachment on BOOKING_CONFIRMED");
        assertEquals("booking_invoice", NotificationType.BOOKING_INVOICE.waTemplate());
        // existing approved templates must keep their variable lists (changing them breaks Meta approval)
        assertEquals(9, NotificationType.BOOKING_CONFIRMED.params().size());
    }

    @Test
    void confirmationEmailListsTheDocumentsToCarry() {
        Map<String, String> v = new HashMap<>();
        v.put("name", "Asha"); v.put("reference", "PRABC123"); v.put("documentsList", "- Driving licence\n- Aadhaar");
        String body = MessageRenderer.render(NotificationType.BOOKING_CONFIRMED.body(), v);
        assertTrue(body.contains("- Driving licence\n- Aadhaar"));
        assertTrue(body.contains("invoice is attached"));
    }

    @Test
    void whatsappParamsNeverContainNewlines() {
        Map<String, String> v = Map.of("name", "A", "reference", "R", "bike", "B", "documents", "one;\ntwo\t three", "city", "C");
        List<String> p = MessageRenderer.whatsappParams(NotificationType.BOOKING_INVOICE, v);
        assertEquals(5, p.size());
        assertFalse(p.get(3).contains("\n") || p.get(3).contains("\t"));
    }

    @Test
    void resendSandboxErrorIsExplainedInPlainWords() {
        String raw = "HTTP 403 {\"statusCode\":403,\"message\":\"You can only send testing emails to your own email address (x@y.com).\",\"name\":\"validation_error\"}";
        String msg = ProviderErrors.resend(raw);
        assertTrue(msg.contains("verify a domain") && msg.contains("SMTP_USERNAME"));
    }

    @Test
    void whatsappErrorCodesMapToFixes() {
        assertTrue(ProviderErrors.whatsapp("HTTP 401 {\"error\":{\"message\":\"Error validating access token\",\"type\":\"OAuthException\",\"code\":190}}").contains("expired"));
        assertTrue(ProviderErrors.whatsapp("HTTP 404 {\"error\":{\"message\":\"(#132001) Template name does not exist\",\"code\":132001}}").contains("TEMPLATE_LANGUAGE"));
        assertTrue(ProviderErrors.whatsapp("HTTP 400 {\"error\":{\"code\":131030}}").contains("allowed list"));
        assertEquals("HTTP 400 {\"x\":1}", ProviderErrors.whatsapp("HTTP 400 {\"x\":1}"));      // unknown: raw text kept
    }
}
