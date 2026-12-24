package com.nexusai.auth;

import com.nexusai.auth.AuthDtos.LoginRequest;
import com.nexusai.auth.AuthDtos.RegisterRequest;
import com.nexusai.auth.AuthDtos.Session;
import com.nexusai.auth.AuthDtos.TokenResponse;
import com.nexusai.common.error.ApiException;
import com.nexusai.security.AccessTokenService;
import com.nexusai.security.SecurityProperties;
import com.nexusai.user.Role;
import com.nexusai.user.RoleName;
import com.nexusai.user.RoleRepository;
import com.nexusai.user.User;
import com.nexusai.user.UserRepository;
import com.nexusai.user.UserResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final int BCRYPT_MAX_BYTES = 72;

    private final UserRepository users;
    private final RoleRepository roles;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder encoder;
    private final AccessTokenService accessTokens;
    private final SecurityProperties properties;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final String dummyHash;

    public AuthService(UserRepository users, RoleRepository roles, RefreshTokenRepository refreshTokens,
                       PasswordEncoder encoder, AccessTokenService accessTokens,
                       SecurityProperties properties, Clock clock) {
        this.users = users;
        this.roles = roles;
        this.refreshTokens = refreshTokens;
        this.encoder = encoder;
        this.accessTokens = accessTokens;
        this.properties = properties;
        this.clock = clock;
        this.dummyHash = encoder.encode("no-such-user-placeholder");
    }

    @Transactional
    public Session register(RegisterRequest request) {
        String email = normalise(request.email());
        if (tooLongForBcrypt(request.password())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Password is too long");
        }
        if (users.existsByEmail(email)) {
            throw new ApiException(HttpStatus.CONFLICT, "Email is already registered");
        }
        Role employee = roles.findByName(RoleName.EMPLOYEE).orElseThrow();
        User user = users.save(new User(employee, email, encoder.encode(request.password()),
                request.fullName().trim(), clock.instant()));
        return openSession(user);
    }

    @Transactional
    public Session login(LoginRequest request) {
        User user = users.findByEmail(normalise(request.email())).orElse(null);
        // Always run one BCrypt comparison, so response time does not reveal which emails exist.
        String hash = user == null ? dummyHash : user.getPasswordHash();
        boolean matches = !tooLongForBcrypt(request.password()) && encoder.matches(request.password(), hash);
        if (user == null || !matches || !user.isEnabled()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
        return openSession(user);
    }

    /**
     * Rotation: each refresh token works once. A second use means it was copied, so every session
     * of that user is revoked. noRollbackFor keeps that revocation although we then throw.
     */
    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public Session refresh(String rawToken) {
        if (rawToken == null) {
            throw new InvalidRefreshTokenException();
        }
        RefreshToken token = refreshTokens.findByTokenHash(sha256(rawToken))
                .orElseThrow(InvalidRefreshTokenException::new);
        Instant now = clock.instant();
        if (refreshTokens.revokeIfActive(token.getId(), now) == 0) {
            refreshTokens.revokeAllForUser(token.getUser().getId(), now);
            throw new InvalidRefreshTokenException();
        }
        User user = token.getUser();
        if (!token.getExpiresAt().isAfter(now) || !user.isEnabled()) {
            throw new InvalidRefreshTokenException();
        }
        return openSession(user);
    }

    @Transactional
    public void logout(String rawToken) {
        if (rawToken != null) {
            refreshTokens.findByTokenHash(sha256(rawToken))
                    .ifPresent(t -> refreshTokens.revokeIfActive(t.getId(), clock.instant()));
        }
    }

    private Session openSession(User user) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expiresAt = clock.instant().plus(properties.jwt().refreshTokenTtl());
        refreshTokens.save(new RefreshToken(user, sha256(raw), expiresAt));
        TokenResponse body = new TokenResponse(accessTokens.issue(user), accessTokens.ttlSeconds(),
                UserResponse.from(user));
        return new Session(body, raw);
    }

    private static String normalise(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean tooLongForBcrypt(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES;
    }

    /** A fast hash is correct here: the input is 256 random bits, not a guessable password. */
    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
