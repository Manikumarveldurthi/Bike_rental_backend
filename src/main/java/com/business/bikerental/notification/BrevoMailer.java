package com.business.bikerental.notification;

import com.business.bikerental.common.BusinessSettings;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class BrevoMailer {
    private final NotificationProperties props;
    private final BusinessSettings settings;
    private final ObjectMapper mapper;

    public BrevoMailer(NotificationProperties props, BusinessSettings settings, ObjectMapper mapper) {
        this.props = props;
        this.settings = settings;
        this.mapper = mapper;
    }

    public boolean configured() {
        return NotificationProperties.has(props.brevoApiKey()) && NotificationProperties.has(props.brevoSenderEmail());
    }

    public String send(String to, String subject, String text, InvoiceAttachment.Pdf pdf) throws Exception {
        Map<String, Object> sender = new LinkedHashMap<>();
        String shopName = settings.get("business.legal_name");
        if (NotificationProperties.has(shopName)) sender.put("name", shopName.trim());
        sender.put("email", props.brevoSenderEmail().trim());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sender", sender);
        body.put("to", List.of(Map.of("email", to.trim())));
        String replyTo = settings.get("business.contact_email");
        if (NotificationProperties.has(replyTo)) body.put("replyTo", Map.of("email", replyTo.trim()));
        body.put("subject", subject);
        body.put("textContent", text);
        if (pdf != null) {
            body.put("attachment", List.of(Map.of("name", pdf.filename(), "content", Base64.getEncoder().encodeToString(pdf.bytes()))));
        }
        try {
            return JsonHttp.postWithHeader(mapper, "https://api.brevo.com/v3/smtp/email", "api-key", props.brevoApiKey().trim(), body)
                    .path("messageId").asText(null);
        } catch (NotificationChannel.PermanentFailure e) {
            throw new NotificationChannel.PermanentFailure(ProviderErrors.brevo(e.getMessage()));
        }
    }
}