package com.business.bikerental.delivery;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Pure fulfilment workflow rules (no I/O) so they can be tested exhaustively. */
public final class DeliveryStateMachine {
    private DeliveryStateMachine() {}

    public enum Status {
        PENDING, CONFIRMED, ASSIGNED, OUT_FOR_DELIVERY, DELIVERED, RENTAL_ACTIVE,
        RETURN_PENDING, RETURNED, COMPLETED, FAILED_DELIVERY, CANCELLED
    }

    /** What delivery staff may set; COMPLETED and re-assignment are owner-only. */
    public static final Set<Status> STAFF_ALLOWED = EnumSet.of(Status.OUT_FOR_DELIVERY, Status.DELIVERED,
            Status.FAILED_DELIVERY, Status.RENTAL_ACTIVE, Status.RETURN_PENDING, Status.RETURNED);

    private static final Map<Status, Set<Status>> NEXT = Map.of(
            Status.CONFIRMED, EnumSet.of(Status.ASSIGNED),
            Status.ASSIGNED, EnumSet.of(Status.OUT_FOR_DELIVERY),
            Status.OUT_FOR_DELIVERY, EnumSet.of(Status.DELIVERED, Status.FAILED_DELIVERY),
            Status.FAILED_DELIVERY, EnumSet.of(Status.OUT_FOR_DELIVERY, Status.ASSIGNED),
            Status.DELIVERED, EnumSet.of(Status.RENTAL_ACTIVE),
            Status.RENTAL_ACTIVE, EnumSet.of(Status.RETURN_PENDING),
            Status.RETURN_PENDING, EnumSet.of(Status.RETURNED),
            Status.RETURNED, EnumSet.of(Status.COMPLETED));

    /** Customer collecting from the shop skips the delivery leg: ASSIGNED -> DELIVERED (handover) is allowed. */
    public static Set<Status> next(Status from, boolean deliveryRequested) {
        Set<Status> out = EnumSet.noneOf(Status.class);
        out.addAll(NEXT.getOrDefault(from, Set.of()));
        if (!deliveryRequested && from == Status.ASSIGNED) {
            out.remove(Status.OUT_FOR_DELIVERY);
            out.add(Status.DELIVERED);
        }
        return out;
    }

    public static boolean allowed(Status from, Status to, boolean deliveryRequested) {
        return next(from, deliveryRequested).contains(to);
    }

    /** Transitions this actor may perform via the status endpoint (assignment has its own endpoint). */
    public static Set<Status> actionable(Status from, boolean deliveryRequested, boolean admin) {
        Set<Status> out = EnumSet.noneOf(Status.class);
        for (Status s : next(from, deliveryRequested)) {
            if (s == Status.ASSIGNED) continue;
            if (admin || STAFF_ALLOWED.contains(s)) out.add(s);
        }
        return out;
    }

    /** Google Maps directions deep link for staff; prefers exact coordinates over the typed address. */
    public static String mapsUrl(Number lat, Number lng, String address) {
        String base = "https://www.google.com/maps/dir/?api=1&destination=";
        if (lat != null && lng != null) return base + lat + "," + lng;
        if (address != null && !address.isBlank()) return base + URLEncoder.encode(address, StandardCharsets.UTF_8);
        return null;
    }
}
