package com.business.bikerental.alert;

import com.business.bikerental.notification.NotificationType;
import java.util.Map;

/**
 * Turns an owner notification into the words and urgency of an on-screen alert. Pure (no I/O), so it is unit-tested.
 * HIGH rings until someone acknowledges it; NORMAL is a single chime.
 */
public final class AlertText {
    private AlertText() {}

    public record Text(String priority, String title, String body) {}

    public static Text of(NotificationType type, Map<String, String> v) {
        return switch (type) {
            case NEW_BOOKING -> new Text("HIGH", fill("New booking {reference}", v),
                    fill("{bike} for {name} ({phone}). Pickup {pickupDate} {pickupTime}. {payStatus}", v));
            case OWNER_OVERDUE -> new Text("HIGH", fill("Bike overdue - {reference}", v),
                    fill("{name} ({phone}) has not returned the {bike}. It was due {returnDate} {returnTime}.", v));
            case FAILED_DELIVERY_OWNER -> new Text("HIGH", fill("Delivery failed - {reference}", v),
                    fill("{name} ({phone}) at {location}.", v));
            case PAYMENT_FAILED_OWNER -> new Text("HIGH", fill("Payment failed - {reference}", v),
                    fill("{name} ({phone}), {amount}.", v));
            case REFUND_REQUIRED_OWNER -> new Text("HIGH", fill("Refund needed - {reference}", v),
                    fill("A payment arrived after the booking expired. {name} ({phone}), {amount}. See Admin > Refunds.", v));
            case REFUND_FAILED_OWNER -> new Text("HIGH", fill("Refund failed - {reference}", v),
                    fill("{name} ({phone}), {amount}. Press Retry in Admin > Refunds.", v));
            case OWNER_DELIVERY_REMINDER -> new Text("NORMAL", fill("Delivery due soon - {reference}", v),
                    fill("{bike} to {name} ({phone}) at {pickupDate} {pickupTime}.", v));
            case OWNER_RETURN_REMINDER -> new Text("NORMAL", fill("Return due soon - {reference}", v),
                    fill("{bike} from {name} ({phone}) is due {returnDate} {returnTime}.", v));
            default -> new Text("NORMAL", fill("Update - {reference}", v), type.name().replace('_', ' ').toLowerCase());
        };
    }

    /** Replaces {key} with its value ("" when missing) and keeps the result inside the column sizes. */
    static String fill(String template, Map<String, String> v) {
        String out = template;
        for (var e : v.entrySet()) out = out.replace("{" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue());
        out = out.replaceAll("\\{[A-Za-z]+}", "").replaceAll("\\s+", " ").replace(" .", ".").replace("( )", "").replace("()", "").trim();
        return out.length() > 380 ? out.substring(0, 377) + "..." : out;
    }
}
