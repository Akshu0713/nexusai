package com.nexusai.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Allows a few sign-in attempts per email and address in each window. An attempt is counted
 * before the password is checked, so parallel guesses cannot all slip under the limit.
 * Held in memory: it resets on restart and is not shared between instances.
 */
@Component
class LoginThrottle {

    static final int MAX_ATTEMPTS = 5;
    static final Duration WINDOW = Duration.ofMinutes(15);
    private static final int CLEAN_ABOVE = 10_000;

    private record Attempts(int count, Instant until) {
    }

    private final ConcurrentHashMap<String, Attempts> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    LoginThrottle(Clock clock) {
        this.clock = clock;
    }

    static String key(String email, String address) {
        return email.strip().toLowerCase(Locale.ROOT) + "|" + address;
    }

    boolean tryAcquire(String key) {
        Instant now = clock.instant();
        if (attempts.size() > CLEAN_ABOVE) {
            attempts.values().removeIf(a -> !a.until().isAfter(now));
        }
        // compute is atomic for one key.
        return attempts.compute(key, (k, a) -> a == null || !a.until().isAfter(now)
                ? new Attempts(1, now.plus(WINDOW))
                : new Attempts(a.count() + 1, a.until())).count() <= MAX_ATTEMPTS;
    }

    void succeeded(String key) {
        attempts.remove(key);
    }
}
