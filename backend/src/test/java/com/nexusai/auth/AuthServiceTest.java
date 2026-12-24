package com.nexusai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nexusai.auth.AuthDtos.LoginRequest;
import com.nexusai.auth.AuthDtos.RegisterRequest;
import com.nexusai.common.error.ApiException;
import com.nexusai.security.AccessTokenService;
import com.nexusai.security.SecurityProperties;
import com.nexusai.user.Role;
import com.nexusai.user.RoleName;
import com.nexusai.user.RoleRepository;
import com.nexusai.user.User;
import com.nexusai.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Mock UserRepository users;
    @Mock RoleRepository roles;
    @Mock RefreshTokenRepository refreshTokens;
    @Mock AccessTokenService accessTokens;

    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);   // low cost keeps tests fast
    private final Role employee = new Role((short) 2, RoleName.EMPLOYEE);
    private AuthService service;

    @BeforeEach
    void setUp() {
        var jwt = new SecurityProperties.Jwt("unused", "nexusai", Duration.ofMinutes(15), Duration.ofDays(7));
        service = new AuthService(users, roles, refreshTokens, encoder, accessTokens,
                new SecurityProperties(jwt, true), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void registrationNormalisesEmailHashesPasswordAndAssignsEmployee() {
        when(roles.findByName(RoleName.EMPLOYEE)).thenReturn(Optional.of(employee));
        when(users.save(any(User.class))).thenAnswer(call -> {
            User user = call.getArgument(0);
            // The ID is normally assigned by JPA; UserResponse tolerates null here.
            return user;
        });

        service.register(new RegisterRequest("  New@Example.COM ", "correct-horse-battery", "New"));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("new@example.com");
        assertThat(saved.getValue().getRole().getName()).isEqualTo(RoleName.EMPLOYEE);
        assertThat(encoder.matches("correct-horse-battery", saved.getValue().getPasswordHash())).isTrue();
    }

    @Test
    void duplicateEmailIsRejectedBeforeAnythingIsSaved() {
        when(users.existsByEmail("taken@example.com")).thenReturn(true);

        assertThatThrownBy(() -> service.register(
                new RegisterRequest("taken@example.com", "correct-horse-battery", "X")))
                .isInstanceOf(ApiException.class);
        verify(users, never()).save(any());
    }

    @Test
    void unknownUserWrongPasswordAndDisabledAccountLookIdentical() {
        User disabled = new User(employee, "off@example.com", encoder.encode("right-password-1"), "Off", NOW);
        disabled.disable();
        User active = new User(employee, "on@example.com", encoder.encode("right-password-1"), "On", NOW);
        when(users.findByEmail("nobody@example.com")).thenReturn(Optional.empty());
        when(users.findByEmail("off@example.com")).thenReturn(Optional.of(disabled));
        when(users.findByEmail("on@example.com")).thenReturn(Optional.of(active));

        for (var request : new LoginRequest[] {
                new LoginRequest("nobody@example.com", "right-password-1"),
                new LoginRequest("off@example.com", "right-password-1"),
                new LoginRequest("on@example.com", "wrong-password-1")}) {
            assertThatThrownBy(() -> service.login(request)).hasMessage("Invalid email or password");
        }
        verify(refreshTokens, never()).save(any());
    }

    @Test
    void unknownRefreshTokenIsRejected() {
        when(refreshTokens.findByTokenHash(AuthService.sha256("nope"))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.refresh("nope")).isInstanceOf(InvalidRefreshTokenException.class);
    }
}
