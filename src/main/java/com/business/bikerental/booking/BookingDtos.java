package com.business.bikerental.booking;

import com.business.bikerental.pricing.PriceCalculator.Quote;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;

public final class BookingDtos {
    private BookingDtos() {}

    public record DeliveryInfo(@Size(max = 500) String address,
                               @DecimalMin("-90") @DecimalMax("90") BigDecimal lat,
                               @DecimalMin("-180") @DecimalMax("180") BigDecimal lng,
                               @Size(max = 500) String instructions) {}

    /** Note: no amounts here. Prices always come from the server. */
    public record CreateBookingRequest(@NotNull Long holdId,
                                       @NotBlank @Size(max = 120) String fullName,
                                       @NotBlank @Pattern(regexp = "^[6-9][0-9]{9}$") String phone,
                                       @NotBlank @Email @Size(max = 190) String email,
                                       boolean deliveryRequested,
                                       @Valid DeliveryInfo delivery,
                                       @Size(max = 30) String couponCode) {}

    public record BookingView(long id, String reference, String status, String fulfilmentStatus, long modelId,
                              Instant pickup, @JsonProperty("return") Instant returnAt, Quote quote, Instant paymentDueBy,
                              String bikeName, boolean deliveryRequested, String deliveryAddress) {}
}
