package com.business.bikerental.booking;

import com.business.bikerental.booking.BookingDtos.*;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.common.response.ApiResponse;
import com.business.bikerental.finance.InvoiceService;
import com.business.bikerental.refund.CancellationService;
import com.business.bikerental.refund.CancellationService.CancelRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class BookingController {
    private final BookingService bookings;
    private final InvoiceService invoices;
    private final CancellationService cancellation;

    public BookingController(BookingService bookings, InvoiceService invoices, CancellationService cancellation) {
        this.bookings = bookings;
        this.invoices = invoices;
        this.cancellation = cancellation;
    }

    @PostMapping("/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<BookingView> create(Authentication auth, @RequestHeader("Idempotency-Key") String key,
                                           @Valid @RequestBody CreateBookingRequest req) {
        if (key.length() < 8 || key.length() > 64) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_IDEMPOTENCY_KEY", "Idempotency-Key must be 8-64 characters");
        }
        return ApiResponse.ok(bookings.create(uid(auth), key, req));
    }

    @GetMapping("/bookings/{reference}")
    public ApiResponse<BookingView> get(Authentication auth, @PathVariable String reference) {
        return ApiResponse.ok(bookings.getForUser(reference, uid(auth), isAdmin(auth)));
    }

    /** Invoice data for the signed-in customer's own paid booking (or any booking for an admin). */
    @GetMapping("/bookings/{reference}/invoice")
    public ApiResponse<InvoiceService.Invoice> invoice(Authentication auth, @PathVariable String reference) {
        return ApiResponse.ok(invoices.invoice(reference, uid(auth), isAdmin(auth)));
    }

    @PostMapping("/bookings/{reference}/cancel")
    public ApiResponse<BookingView> cancel(Authentication auth, @PathVariable String reference,
                                           @Valid @RequestBody(required = false) CancelRequest body) {
        return ApiResponse.ok(cancellation.cancel(reference, uid(auth), isAdmin(auth), body));
    }

    /** What a cancellation would cost / refund right now, so the customer can decide before confirming. */
    @GetMapping("/bookings/{reference}/cancellation-quote")
    public ApiResponse<CancellationService.Quote> cancellationQuote(Authentication auth, @PathVariable String reference) {
        return ApiResponse.ok(cancellation.quote(reference, uid(auth), isAdmin(auth)));
    }

    /** Refund status of a cancelled booking (null data when nothing was refunded). */
    @GetMapping("/bookings/{reference}/refund")
    public ApiResponse<CancellationService.RefundStatus> refund(Authentication auth, @PathVariable String reference) {
        return ApiResponse.ok(cancellation.refundFor(reference, uid(auth), isAdmin(auth)));
    }

    @GetMapping("/customers/bookings")
    public ApiResponse<List<BookingView>> mine(Authentication auth) {
        return ApiResponse.ok(bookings.listForUser(uid(auth)));
    }

    private static Long uid(Authentication a) { return (Long) a.getPrincipal(); }
    private static boolean isAdmin(Authentication a) {
        return a.getAuthorities().stream().anyMatch(g -> g.getAuthority().equals("ROLE_ADMIN"));
    }
}
