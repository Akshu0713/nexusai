package com.nexusai.user;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    /** The ID comes from the verified token, never from the request, so there is nothing to tamper with. */
    @GetMapping("/users/me")
    UserResponse me(@AuthenticationPrincipal Jwt jwt) {
        return userService.get(UUID.fromString(jwt.getSubject()));
    }

    record SetEnabledRequest(@NotNull Boolean enabled) {
    }

    @PatchMapping("/admin/users/{id}")
    UserResponse setEnabled(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                            @Valid @RequestBody SetEnabledRequest request) {
        return userService.setEnabled(id, UUID.fromString(jwt.getSubject()), request.enabled());
    }

    @GetMapping("/admin/users")
    PageResponse<UserResponse> list(@PageableDefault(size = 20, sort = "email") Pageable pageable) {
        return userService.list(pageable);
    }
}
