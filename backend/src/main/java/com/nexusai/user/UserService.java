package com.nexusai.user;

import com.nexusai.auth.RefreshTokenRepository;
import com.nexusai.common.error.ApiException;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class UserService {

    private static final Set<String> SORTABLE = Set.of("email", "fullName", "createdAt");

    private final UserRepository users;

    private final RefreshTokenRepository refreshTokens;
    private final Clock clock;

    public UserService(UserRepository users, RefreshTokenRepository refreshTokens, Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.clock = clock;
    }

    public UserResponse get(UUID id) {
        return users.findWithRoleById(id)
                .map(UserResponse::from)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
    }

    /**
     * A disabled user is rejected on their next request. Their refresh tokens are revoked too,
     * so enabling the account again does not bring an old session back.
     */
    @Transactional
    public UserResponse setEnabled(UUID id, UUID callerId, boolean enabled) {
        if (id.equals(callerId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "You cannot disable or enable yourself");
        }
        User user = users.findWithRoleById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
        if (enabled) {
            user.enable();
        } else {
            user.disable();
        }
        UserResponse response = UserResponse.from(user);   // before the bulk update below
        if (!enabled) {
            refreshTokens.revokeAllForUser(id, clock.instant());
        }
        return response;
    }

    public PageResponse<UserResponse> list(Pageable pageable) {
        // Sorting is allow-listed: a client must not sort by passwordHash or trigger a 500 with a bad name.
        if (pageable.getSort().stream().anyMatch(order -> !SORTABLE.contains(order.getProperty()))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Sortable fields: email, fullName, createdAt");
        }
        return PageResponse.from(users.findAll(pageable).map(UserResponse::from));
    }
}
