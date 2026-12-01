package com.business.bikerental.notification;

import com.business.bikerental.common.exception.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Transactional email. Two routes, chosen by configuration:
 *  1. SMTP (Gmail etc.) when SMTP_USERNAME + SMTP_PASSWORD are set: works for any recipient, no own domain needed.
 *  2. Resend's HTTP API otherwise (needs a domain verified in Resend, or it can only email its own account owner).
 * Messages that carry an invoice (see NotificationType#emailInvoice) get the PDF attached.
 */
@Component
public class EmailChannel implements NotificationChannel {
    private static final Logger log = LoggerFactory.getLogger(EmailChannel.class);

    private final NotificationProperties props;
    private final ObjectMapper mapper;
    private final SmtpMailer smtp;
    private final BrevoMailer brevo;
    private final InvoiceAttachment invoices;

    public EmailChannel(NotificationProperties props, ObjectMapper mapper, SmtpMailer smtp, BrevoMailer brevo, InvoiceAttachment invoices) {
        this.props = props;
        this.mapper = mapper;
        this.smtp = smtp;
        this.brevo = brevo;
        this.invoices = invoices;
    }

    @Override public String name() { return "EMAIL"; }

    @Override public boolean configured() {
    	return brevo.configured() || smtp.configured() || (NotificationProperties.has(props.resendApiKey()) && NotificationProperties.has(props.emailFrom()));
    }

    @Override
    public String send(String recipient, NotificationType type, Map<String, String> vars) throws Exception {
        String subject = MessageRenderer.render(type.subject(), vars);
        String text = MessageRenderer.render(type.body(), vars);
        InvoiceAttachment.Pdf pdf = type.emailInvoice() ? invoiceOrNull(vars.get("reference")) : null;

        if (brevo.configured()) return brevo.send(recipient, subject, text, pdf);
        if (smtp.configured()) return smtp.send(recipient, subject, text, pdf);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("from", props.emailFrom());
        body.put("to", List.of(recipient));
        body.put("subject", subject);
        body.put("text", text);
        if (pdf != null) {
            body.put("attachments", List.of(Map.of("filename", pdf.filename(), "content", Base64.getEncoder().encodeToString(pdf.bytes()))));
        }
        try {
            return JsonHttp.post(mapper, "https://api.resend.com/emails", props.resendApiKey(), body).path("id").asText(null);
        } catch (PermanentFailure e) {
            throw new PermanentFailure(ProviderErrors.resend(e.getMessage()));
        }
    }

    /** The confirmation email matters more than its attachment: if the booking has no invoice, send the email without one. */
    private InvoiceAttachment.Pdf invoiceOrNull(String reference) {
        try {
            return invoices.forReference(reference);
        } catch (ApiException e) {
            log.warn("No invoice attached to email for {}: {}", reference, e.getMessage());
            return null;
        }
    }
}
