package com.business.bikerental.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * WhatsApp Business Cloud API, approved-template messages (the only kind allowed outside a 24h chat window).
 * The invoice message uses a template whose HEADER is a document: the PDF is uploaded to WhatsApp first, then referenced by id.
 */
@Component
public class WhatsAppChannel implements NotificationChannel {
    private final NotificationProperties props;
    private final ObjectMapper mapper;
    private final InvoiceAttachment invoices;

    public WhatsAppChannel(NotificationProperties props, ObjectMapper mapper, InvoiceAttachment invoices) {
        this.props = props;
        this.mapper = mapper;
        this.invoices = invoices;
    }

    @Override public String name() { return "WHATSAPP"; }

    @Override public boolean configured() {
        return NotificationProperties.has(props.twilioAccountSid()) && NotificationProperties.has(props.twilioAuthToken());
    }

    @Override
    public String send(String recipient, NotificationType type, Map<String, String> vars) throws Exception {
        try {
            String digits = recipient.replaceAll("\\D", "");               // service passes e.g. 919876543210
            String from = NotificationProperties.has(props.twilioWhatsappFrom()) ? props.twilioWhatsappFrom() : "whatsapp:+14155238886";
            var res = JsonHttp.postForm(mapper,
                "https://api.twilio.com/2010-04-01/Accounts/" + props.twilioAccountSid().trim() + "/Messages.json",
                props.twilioAccountSid().trim(), props.twilioAuthToken().trim(),
                Map.of("From", from, "To", "whatsapp:+" + digits, "Body", MessageRenderer.render(type.body(), vars)));
            return res.path("sid").asText(null);
        } catch (PermanentFailure e) {
            throw new PermanentFailure(ProviderErrors.whatsapp(e.getMessage()));
        }
    }

    private String graph(String edge) {
        return "https://graph.facebook.com/" + props.graphVersion() + "/" + props.whatsappPhoneNumberId().trim() + "/" + edge;
    }

    /** POST /{phone-number-id}/media (multipart). Returns the media id used in the template's document header. */
    private String uploadPdf(InvoiceAttachment.Pdf pdf) throws Exception {
        String boundary = "----prboundary" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        field(out, boundary, "messaging_product", "whatsapp");
        field(out, boundary, "type", "application/pdf");
        write(out, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + pdf.filename().replace("\"", "") + "\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n");
        out.writeBytes(pdf.bytes());
        write(out, "\r\n--" + boundary + "--\r\n");
        String id = JsonHttp.postMultipart(mapper, graph("media"), props.whatsappAccessToken().trim(), boundary, out.toByteArray())
                .path("id").asText(null);
        if (id == null || id.isBlank()) throw new IllegalStateException("WhatsApp media upload returned no id");
        return id;
    }

    private static void field(ByteArrayOutputStream out, String boundary, String name, String value) {
        write(out, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n");
    }

    private static void write(ByteArrayOutputStream out, String s) { out.writeBytes(s.getBytes(StandardCharsets.UTF_8)); }
}
