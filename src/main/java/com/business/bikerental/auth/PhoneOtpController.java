package com.business.bikerental.auth;

import com.business.bikerental.auth.AuthDtos.UserSummary;
import com.business.bikerental.auth.PhoneOtpService.SendResult;
import com.business.bikerental.common.response.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Signed-in customers only (deliberately NOT under /auth/**, which is public). */
@RestController
@RequestMapping("/api/v1/customers/phone")
public class PhoneOtpController {
    public record VerifyRequest(@NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "must be the 6-digit code") String code) {}

    private final PhoneOtpService otp;

    public PhoneOtpController(PhoneOtpService otp) {
        this.otp = otp;
    }

    @PostMapping("/send-otp")
    public ApiResponse<SendResult> send(Authentication auth) {
        return ApiResponse.ok(otp.send((Long) auth.getPrincipal()));
    }

    @PostMapping("/verify")
    public ApiResponse<UserSummary> verify(Authentication auth, @Valid @RequestBody VerifyRequest req) {
        return ApiResponse.ok(otp.verify((Long) auth.getPrincipal(), req.code()));
    }
}
