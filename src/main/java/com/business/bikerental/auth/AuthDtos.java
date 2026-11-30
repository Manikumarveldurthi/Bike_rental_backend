package com.business.bikerental.auth;

import com.business.bikerental.user.Role;
import com.business.bikerental.user.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class AuthDtos {
    private AuthDtos() {}

    public record RegisterRequest(
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Email @Size(max = 190) String email,
            @NotBlank @Pattern(regexp = "^[6-9][0-9]{9}$", message = "must be a valid 10-digit Indian mobile number") String phone,
            @NotBlank @Size(min = 8, max = 72) String password) {}

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {}

    public record RefreshRequest(@NotBlank String refreshToken) {}

    public record ForgotPasswordRequest(@NotBlank @Email @Size(max = 190) String email) {}

    public record ResetPasswordRequest(@NotBlank @Size(max = 100) String token, @NotBlank @Size(min = 8, max = 72) String newPassword) {}

    public record VerifyEmailRequest(@NotBlank @Size(max = 100) String token) {}

    public record UserSummary(Long id, String fullName, String email, String phone, boolean emailVerified, boolean phoneVerified, List<String> roles) {
        public static UserSummary from(User u) {
            return new UserSummary(u.getId(), u.getFullName(), u.getEmail(), u.getPhone(), u.isEmailVerified(), u.isPhoneVerified(),
                    u.getRoles().stream().map(Role::getName).sorted().toList());
        }
    }

    public record AuthResponse(String accessToken, String refreshToken, String tokenType,
                               long expiresInSeconds, UserSummary user) {}
}
