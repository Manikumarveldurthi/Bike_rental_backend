package com.business.bikerental.user;

import com.business.bikerental.auth.AuthDtos.UserSummary;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.common.response.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {
    public record UpdateProfileRequest(@NotBlank @Size(max = 120) String fullName) {}
    public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank @Size(min = 8, max = 72) String newPassword) {}

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final com.business.bikerental.auth.AccountTokenService accountTokens;

    public UserController(UserRepository users, PasswordEncoder encoder, com.business.bikerental.auth.AccountTokenService accountTokens) {
        this.users = users;
        this.encoder = encoder;
        this.accountTokens = accountTokens;
    }

    /** Re-sends the "confirm your email" link (max 3 per hour). */
    @PostMapping("/me/verify-email/send")
    public ApiResponse<String> sendVerification(Authentication authentication) {
        accountTokens.sendEmailVerification((Long) authentication.getPrincipal());
        return ApiResponse.ok("SENT_IF_NOT_VERIFIED");
    }

    private User load(Authentication authentication) {
        return users.findById((Long) authentication.getPrincipal())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Account no longer exists"));
    }

    /** Only the display name is editable here; changing email/phone needs re-verification (OTP flow, pending). */
    @PutMapping("/me")
    @Transactional
    public ApiResponse<UserSummary> update(Authentication authentication, @Valid @RequestBody UpdateProfileRequest req) {
        User user = load(authentication);
        user.rename(req.fullName().trim());
        return ApiResponse.ok(UserSummary.from(users.save(user)));
    }

    /** Refresh tokens issued before the change are revoked; an access token already issued lives out its 15 minutes. */
    @PostMapping("/me/password")
    @Transactional
    public ApiResponse<String> changePassword(Authentication authentication, @Valid @RequestBody ChangePasswordRequest req) {
        User user = load(authentication);
        if (!encoder.matches(req.currentPassword(), user.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD", "Your current password is incorrect");
        }
        if (req.currentPassword().equals(req.newPassword())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SAME_PASSWORD", "Choose a password different from the current one");
        }
        user.changePasswordHash(encoder.encode(req.newPassword()));
        user.revokeTokens();                       // other sessions must sign in again
        users.save(user);
        return ApiResponse.ok("PASSWORD_CHANGED");
    }

    @GetMapping("/me")
    public ApiResponse<UserSummary> me(Authentication authentication) {
        return ApiResponse.ok(UserSummary.from(load(authentication)));
    }
}
