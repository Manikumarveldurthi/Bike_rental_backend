package com.business.bikerental.notification;

import java.util.List;

/**
 * Every message the platform sends. {key} placeholders are filled from booking variables at send time.
 * For WhatsApp, `params` is the ordered list that maps to {{1}}, {{2}}... in the template approved in Meta.
 * Template names/param order here MUST match what you register in WhatsApp Manager (see docs/WHATSAPP_TEMPLATES.md).
 */
public enum NotificationType {
    BOOKING_CONFIRMED(Audience.CUSTOMER, "booking_confirmed",
            List.of("name", "reference", "bike", "pickupDate", "pickupTime", "returnDate", "location", "amount", "city"),
            "Booking confirmed – {reference}",
            "Hello {name},\n\nYour bike rental booking has been confirmed!\n\nBooking ID: {reference}\nBike: {bike}\nPickup Date: {pickupDate}\nPickup Time: {pickupTime}\nReturn Date: {returnDate}\nReturn Time: {returnTime}\nPickup Location: {location}\nTotal Amount: {amount}\nPayment: {payStatus}\n\nPlease carry these documents when you receive the bike:\n{documentsList}\n\nYour invoice is attached to this email as a PDF.\n\nThank you for choosing our bike rental service in {city}!",
            Attach.EMAIL_INVOICE),
    BOOKING_INVOICE(Audience.CUSTOMER, "booking_invoice",
            List.of("name", "reference", "bike", "documents", "city"),
            null,       // WhatsApp only: the email version of the invoice is attached to BOOKING_CONFIRMED
            "Hello {name},\n\nYour invoice for booking {reference} ({bike}) is attached.\n\nPlease carry: {documents}.\n\nThank you for choosing our bike rental service in {city}!",
            Attach.WA_INVOICE_HEADER),
    NEW_BOOKING(Audience.OWNER, "owner_new_booking",
            List.of("reference", "name", "phone", "bike", "pickupDate", "pickupTime", "mapsLink", "payStatus"),
            "New booking {reference}",
            "NEW BIKE RENTAL BOOKING\n\nBooking ID: {reference}\nCustomer: {name}\nPhone: {phone}\nBike: {bike}\nDelivery Date: {pickupDate}\nDelivery Time: {pickupTime}\nLocation: {mapsLink}\nPayment Status: {payStatus}\n\nPlease prepare the bike for delivery."),
    BOOKING_CANCELLED(Audience.CUSTOMER, "booking_cancelled",
            List.of("name", "reference", "bike"),
            "Booking {reference} cancelled",
            "Hello {name},\n\nYour booking {reference} for the {bike} has been cancelled."),
    DELIVERED(Audience.CUSTOMER, "delivery_completed",
            List.of("name", "reference", "bike", "returnDate", "returnTime"),
            "Your bike has been delivered – {reference}",
            "Hello {name},\n\nYour {bike} has been delivered (booking {reference}). Please return it by {returnDate} at {returnTime}.\n\nRide safe!"),
    DELIVERY_REMINDER(Audience.CUSTOMER, "delivery_reminder",
            List.of("name", "reference", "bike", "pickupDate", "pickupTime", "location"),
            "Reminder: bike booking {reference} on {pickupDate} {pickupTime}",
            "Hello {name},\n\nReminder: your {bike} (booking {reference}) is scheduled for {pickupDate} at {pickupTime}.\nLocation: {location}\n\nPlease keep these documents ready:\n{documentsList}"),
    OWNER_DELIVERY_REMINDER(Audience.OWNER, "owner_delivery_reminder",
            List.of("reference", "name", "phone", "bike", "pickupDate", "pickupTime", "mapsLink"),
            "Upcoming delivery {reference}",
            "UPCOMING DELIVERY\n\nBooking ID: {reference}\nCustomer: {name} ({phone})\nBike: {bike}\nWhen: {pickupDate} {pickupTime}\nLocation: {mapsLink}"),
    RETURN_REMINDER(Audience.CUSTOMER, "return_reminder",
            List.of("name", "reference", "bike", "returnDate", "returnTime"),
            "Reminder: return your bike by {returnTime}",
            "Hello {name},\n\nPlease return the {bike} (booking {reference}) on {returnDate} by {returnTime}."),
    OWNER_RETURN_REMINDER(Audience.OWNER, "owner_return_reminder",
            List.of("reference", "name", "phone", "bike", "returnDate", "returnTime"),
            "Upcoming return {reference}",
            "UPCOMING RETURN\n\nBooking ID: {reference}\nCustomer: {name} ({phone})\nBike: {bike}\nDue: {returnDate} {returnTime}"),
    OVERDUE_RETURN(Audience.CUSTOMER, "return_overdue",
            List.of("name", "reference", "bike", "returnDate", "returnTime"),
            "Your bike return is overdue – {reference}",
            "Hello {name},\n\nYour {bike} (booking {reference}) was due back on {returnDate} at {returnTime}. Please return it as soon as possible or contact us."),
    OWNER_OVERDUE(Audience.OWNER, "owner_return_overdue",
            List.of("reference", "name", "phone", "bike", "returnDate", "returnTime"),
            "OVERDUE return {reference}",
            "OVERDUE RETURN\n\nBooking ID: {reference}\nCustomer: {name} ({phone})\nBike: {bike}\nWas due: {returnDate} {returnTime}"),
    FAILED_DELIVERY_OWNER(Audience.OWNER, "owner_failed_delivery",
            List.of("reference", "name", "phone", "location", "mapsLink"),
            "FAILED delivery {reference}",
            "DELIVERY FAILED\n\nBooking ID: {reference}\nCustomer: {name} ({phone})\nLocation: {location}\nMap: {mapsLink}"),
    PAYMENT_FAILED_OWNER(Audience.OWNER, "owner_payment_failed",
            List.of("reference", "name", "phone", "amount"),
            "Payment failed {reference}",
            "PAYMENT FAILED\n\nBooking ID: {reference}\nCustomer: {name} ({phone})\nAmount: {amount}"),
    PASSWORD_RESET(Audience.CUSTOMER, null,
            List.of("name", "link", "minutes"),
            "Reset your password",
            "Hello {name},\n\nWe received a request to reset your password. Use this link within {minutes} minutes:\n\n{link}\n\nIf you did not ask for this, ignore this email; your password will not change."),
    EMAIL_VERIFY(Audience.CUSTOMER, null,
            List.of("name", "link", "minutes"),
            "Confirm your email address",
            "Hello {name},\n\nPlease confirm your email address using this link (valid for {minutes} minutes):\n\n{link}"),
    REFUND_REQUIRED_OWNER(Audience.OWNER, "owner_refund_required",
            List.of("reference", "name", "phone", "amount"),
            "REFUND needed {reference}",
            "REFUND REQUIRED\n\nA payment arrived after the reservation expired.\nBooking ID: {reference}\nCustomer: {name} ({phone})\nAmount: {amount}"),
    /** WhatsApp only: 6-digit mobile verification code. In Meta this must be registered as an AUTHENTICATION template (see docs/WHATSAPP_TEMPLATES.md). */
    PHONE_OTP(Audience.CUSTOMER, "phone_otp",
            List.of("code", "minutes"),
            "Your Pondy Rides verification code",          // the same message can also go by email (setting otp.delivery)
            "{code} is your Pondy Rides verification code. It is valid for {minutes} minutes. Do not share this code with anyone."),
    /** Email only (no WhatsApp template to get approved): sent when a paid booking is cancelled and money is on its way back. */
    REFUND_INITIATED(Audience.CUSTOMER, null,
            List.of("name", "reference", "bike", "refundAmount", "refundPercent"),
            "Refund for booking {reference}",
            "Hello {name},\n\nYour booking {reference} ({bike}) has been cancelled.\n\nA refund of {refundAmount} ({refundPercent}% of the amount you paid) has been started to your original payment method. Banks usually take 5-7 working days to show it.\n\nIf it has not arrived after that, please contact us with your booking ID."),
    /** Email only, to the owner: a refund could not be sent and needs a retry or a manual refund. */
    REFUND_FAILED_OWNER(Audience.OWNER, null,
            List.of("reference", "name", "phone", "amount"),
            "REFUND FAILED {reference}",
            "REFUND COULD NOT BE SENT\n\nBooking ID: {reference}\nCustomer: {name} ({phone})\nBooking total: {amount}\n\nOpen Admin -> Refunds and press Retry, or refund it from the Razorpay dashboard.");

    public enum Audience { CUSTOMER, OWNER }

    /** Whether the invoice PDF travels with the message: attached to the email, or as the WhatsApp template's document header. */
    public enum Attach { NONE, EMAIL_INVOICE, WA_INVOICE_HEADER }

    private final Audience audience;
    private final String waTemplate;
    private final List<String> params;
    private final String subject;
    private final String body;
    private final Attach attach;

    NotificationType(Audience audience, String waTemplate, List<String> params, String subject, String body) {
        this(audience, waTemplate, params, subject, body, Attach.NONE);
    }

    NotificationType(Audience audience, String waTemplate, List<String> params, String subject, String body, Attach attach) {
        this.attach = attach;
        this.audience = audience;
        this.waTemplate = waTemplate;
        this.params = params;
        this.subject = subject;
        this.body = body;
    }

    public Audience audience() { return audience; }
    /** null for email-only messages (password reset, email verification). */
    public String waTemplate() { return waTemplate; }
    public boolean hasWhatsapp() { return waTemplate != null; }
    /** false for WhatsApp-only messages (no email subject). */
    public boolean hasEmail() { return subject != null; }
    public boolean emailInvoice() { return attach == Attach.EMAIL_INVOICE; }
    public boolean waInvoiceHeader() { return attach == Attach.WA_INVOICE_HEADER; }
    public List<String> params() { return params; }
    public String subject() { return subject; }
    public String body() { return body; }
}
