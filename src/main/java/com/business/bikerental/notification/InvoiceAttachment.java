package com.business.bikerental.notification;

import com.business.bikerental.common.BusinessSettings;
import com.business.bikerental.finance.InvoiceService;
import com.business.bikerental.finance.InvoicePdf;
import org.springframework.stereotype.Component;

/** Builds the invoice PDF for a booking at SEND time, from the stored booking (never from anything the customer typed). */
@Component
public class InvoiceAttachment {
    public record Pdf(String filename, byte[] bytes) {}

    private final InvoiceService invoices;
    private final BusinessSettings settings;

    public InvoiceAttachment(InvoiceService invoices, BusinessSettings settings) {
        this.invoices = invoices;
        this.settings = settings;
    }

    /** @throws com.business.bikerental.common.exception.ApiException if the booking has no invoice (not paid / not found). */
    public Pdf forReference(String reference) {
        var inv = invoices.invoice(reference, null, true);     // admin=true: this is the system acting, not a customer request
        return new Pdf(inv.invoiceNumber() + ".pdf", InvoicePdf.render(inv, settings.zone()));
    }
}
