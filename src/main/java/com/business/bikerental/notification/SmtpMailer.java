package com.business.bikerental.notification;

import com.business.bikerental.common.BusinessSettings;
import jakarta.mail.internet.MimeMessage;
import java.util.Properties;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * Sends email over SMTP, e.g. Gmail (smtp.gmail.com:587, STARTTLS) with an App Password. This is the route that needs no
 * own domain: Resend's free test sender can only email its account owner. Used only when SMTP_USERNAME and SMTP_PASSWORD are set.
 * Gmail always sends "From" the logged-in account, so SMTP_USERNAME is the sender address.
 */
@Component
public class SmtpMailer {
    private final NotificationProperties props;
    private final BusinessSettings settings;
    private volatile JavaMailSenderImpl sender;

    public SmtpMailer(NotificationProperties props, BusinessSettings settings) {
        this.props = props;
        this.settings = settings;
    }

    public boolean configured() {
        return NotificationProperties.has(props.smtpUsername()) && NotificationProperties.has(props.smtpPassword());
    }

    /** @param pdf optional attachment. @return a provider id for the log. */
    public String send(String to, String subject, String text, InvoiceAttachment.Pdf pdf) throws Exception {
        JavaMailSenderImpl s = sender();
        MimeMessage msg = s.createMimeMessage();
        MimeMessageHelper h = new MimeMessageHelper(msg, pdf != null, "UTF-8");
        String shopName = settings.get("business.legal_name");
        if (NotificationProperties.has(shopName)) h.setFrom(props.smtpUsername(), shopName.trim());
        else h.setFrom(props.smtpUsername());
        String replyTo = settings.get("business.contact_email");
        if (NotificationProperties.has(replyTo)) h.setReplyTo(replyTo.trim());
        h.setTo(to.trim());
        h.setSubject(subject);
        h.setText(text, false);
        if (pdf != null) h.addAttachment(pdf.filename(), new ByteArrayResource(pdf.bytes()), "application/pdf");
        try {
            s.send(msg);
        } catch (MailAuthenticationException e) {
            throw new NotificationChannel.PermanentFailure("SMTP login rejected. For Gmail turn on 2-Step Verification and use an App Password "
                    + "(not your normal password) as SMTP_PASSWORD, with your full Gmail address as SMTP_USERNAME.");
        }
        return "smtp";
    }

    private JavaMailSenderImpl sender() {
        JavaMailSenderImpl s = sender;
        if (s == null) {
            synchronized (this) {
                if (sender == null) {
                    JavaMailSenderImpl n = new JavaMailSenderImpl();
                    n.setHost(NotificationProperties.has(props.smtpHost()) ? props.smtpHost().trim() : "smtp.gmail.com");
                    n.setPort(props.smtpPort() == null ? 587 : props.smtpPort());
                    n.setUsername(props.smtpUsername().trim());
                    n.setPassword(props.smtpPassword().replaceAll("\\s", ""));      // Google shows App Passwords with spaces
                    n.setDefaultEncoding("UTF-8");
                    Properties p = n.getJavaMailProperties();
                    p.put("mail.transport.protocol", "smtp");
                    p.put("mail.smtp.auth", "true");
                    if (n.getPort() == 465) p.put("mail.smtp.ssl.enable", "true");
                    else { p.put("mail.smtp.starttls.enable", "true"); p.put("mail.smtp.starttls.required", "true"); }
                    p.put("mail.smtp.connectiontimeout", "10000");
                    p.put("mail.smtp.timeout", "20000");
                    p.put("mail.smtp.writetimeout", "20000");
                    sender = n;
                }
                s = sender;
            }
        }
        return s;
    }
}
