package com.nexusai.auth;

import com.nexusai.common.error.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import com.nexusai.auth.AuthDtos.LoginRequest;
import com.nexusai.auth.AuthDtos.RegisterRequest;
import com.nexusai.auth.AuthDtos.Session;
import com.nexusai.auth.AuthDtos.TokenResponse;
import com.nexusai.security.SecurityProperties;
import jakarta.validation.Valid;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    static final String COOKIE = "refresh_token";
    /** A cross-site form cannot add this header, and we allow no cross-origin requests. */
    static final String CSRF_HEADER = "X-CSRF-Protection";

    private final AuthService authService;
    private final SecurityProperties properties;

    private final LoginThrottle throttle;

    public AuthController(AuthService authService, SecurityProperties properties, LoginThrottle throttle) {
        this.throttle = throttle;
        this.authService = authService;
        this.properties = properties;
    }

    @PostMapping("/register")
    ResponseEntity<TokenResponse> register(@Valid @RequestBody RegisterRequest request) {
        return respond(HttpStatus.CREATED, authService.register(request));
    }

    @PostMapping("/login")
    ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        String key = LoginThrottle.key(request.email(), http.getRemoteAddr());
        if (!throttle.tryAcquire(key)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many sign-in attempts. Try again in 15 minutes.");
        }
        Session session = authService.login(request);
        throttle.succeeded(key);
        return respond(HttpStatus.OK, session);
    }

    @PostMapping("/refresh")
    ResponseEntity<TokenResponse> refresh(@CookieValue(name = COOKIE, required = false) String token,
                                          @RequestHeader(CSRF_HEADER) String csrf) {
        return respond(HttpStatus.OK, authService.refresh(token));
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(@CookieValue(name = COOKIE, required = false) String token,
                                @RequestHeader(CSRF_HEADER) String csrf) {
        authService.logout(token);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString())
                .build();
    }

    private ResponseEntity<TokenResponse> respond(HttpStatus status, Session session) {
        ResponseCookie cookie = cookie(session.refreshToken(), properties.jwt().refreshTokenTtl());
        return ResponseEntity.status(status)
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(session.body());
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE, value)
                .httpOnly(true)
                .secure(properties.cookieSecure())
                .sameSite("Strict")
                .path("/api/v1/auth")
                .maxAge(maxAge)
                .build();
    }
}
