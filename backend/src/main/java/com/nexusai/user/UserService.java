package com.nexusai.user;

import com.nexusai.common.error.ApiException;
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

    public UserService(UserRepository users) {
        this.users = users;
    }

    public UserResponse get(UUID id) {
        return users.findWithRoleById(id)
                .map(UserResponse::from)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
    }

    /** A disabled user cannot sign in or refresh. An access token already issued lasts until it expires. */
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
        return UserResponse.from(user);
    }

    public PageResponse<UserResponse> list(Pageable pageable) {
        // Sorting is allow-listed: a client must not sort by passwordHash or trigger a 500 with a bad name.
        if (pageable.getSort().stream().anyMatch(order -> !SORTABLE.contains(order.getProperty()))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Sortable fields: email, fullName, createdAt");
        }
        return PageResponse.from(users.findAll(pageable).map(UserResponse::from));
    }
}
