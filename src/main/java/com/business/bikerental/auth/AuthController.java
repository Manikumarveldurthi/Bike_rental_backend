package com.business.bikerental.auth;

import com.business.bikerental.auth.AuthDtos.*;
import com.business.bikerental.common.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** OTP verification, email verification and password reset are pending (Phase 4/6). */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService auth;
    private final AccountTokenService accountTokens;

    public AuthController(AuthService auth, AccountTokenService accountTokens) {
        this.auth = auth;
        this.accountTokens = accountTokens;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AuthResponse> register(@Valid @RequestBody RegisterRequest req) {
        return ApiResponse.ok(auth.register(req));
    }

    @PostMapping("/login")
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest req) {
        return ApiResponse.ok(auth.login(req));
    }

    /** Always the same answer, whether or not the account exists (no account enumeration). */
    @PostMapping("/forgot-password")
    public ApiResponse<String> forgotPassword(@Valid @RequestBody ForgotPasswordRequest req) {
        accountTokens.sendPasswordReset(req.email());
        return ApiResponse.ok("IF_ACCOUNT_EXISTS_EMAIL_SENT");
    }

    @PostMapping("/reset-password")
    public ApiResponse<String> resetPassword(@Valid @RequestBody ResetPasswordRequest req) {
        accountTokens.resetPassword(req.token(), req.newPassword());
        return ApiResponse.ok("PASSWORD_RESET");
    }

    @PostMapping("/verify-email")
    public ApiResponse<String> verifyEmail(@Valid @RequestBody VerifyEmailRequest req) {
        accountTokens.verifyEmail(req.token());
        return ApiResponse.ok("EMAIL_VERIFIED");
    }

    @PostMapping("/refresh")
    public ApiResponse<AuthResponse> refresh(@Valid @RequestBody RefreshRequest req) {
        return ApiResponse.ok(auth.refresh(req));
    }
}
