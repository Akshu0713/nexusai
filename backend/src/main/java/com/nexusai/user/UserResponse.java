package com.nexusai.user;

import java.time.Instant;
import java.util.UUID;

/** What leaves the API. The entity, with its password hash, never does. */
public record UserResponse(UUID id, String email, String fullName, RoleName role, boolean enabled, Instant createdAt) {

    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getFullName(),
                user.getRole().getName(), user.isEnabled(), user.getCreatedAt());
    }
}
