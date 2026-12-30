package com.nexusai.auth;

import com.nexusai.user.UserResponse;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {
    }

    /** No role field: a client cannot ask to become an admin. */
    public record RegisterRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 12, max = 72) String password,
            @NotBlank @Size(max = 120) String fullName) {
    }

    public record LoginRequest(
            @NotBlank @Size(max = 254) String email,
            @NotBlank @Size(max = 72) String password) {
    }

    public record TokenResponse(String accessToken, long expiresInSeconds, UserResponse user) {
    }

    /** Service result: the raw refresh token goes into a cookie, never into the JSON body. */
    public record Session(TokenResponse body, String refreshToken) {
    }

    public record AuthConfig(boolean registrationEnabled) {
    }
}
