package com.business.bikerental.booking;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.time.LocalDateTime;

public final class HoldDtos {
    private HoldDtos() {}

    /** pickup / return: local business-time ISO date-times. */
    public record HoldRequest(@NotNull Long modelId, @NotNull LocalDateTime pickup,
                              @NotNull @JsonProperty("return") LocalDateTime returnAt) {}

    public record HoldResponse(Long holdId, Long modelId, Instant pickup,
                               @JsonProperty("return") Instant returnAt, Instant expiresAt) {}
}
