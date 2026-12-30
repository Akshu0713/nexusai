package com.nexusai.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class LoginThrottleTest {

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
    private final LoginThrottle throttle = new LoginThrottle(new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    });

    private void useUp(String key) {
        for (int i = 0; i < LoginThrottle.MAX_ATTEMPTS; i++) {
            assertThat(throttle.tryAcquire(key)).isTrue();
        }
    }

    @Test
    void theSixthAttemptIsBlockedForThatKeyOnly() {
        useUp("a");

        assertThat(throttle.tryAcquire("a")).isFalse();
        assertThat(throttle.tryAcquire("b")).isTrue();
    }

    @Test
    void theLimitEndsWithTheWindowOrAfterASuccess() {
        useUp("a");
        now.set(now.get().plus(LoginThrottle.WINDOW).plus(Duration.ofSeconds(1)));
        useUp("a");

        throttle.succeeded("a");
        assertThat(throttle.tryAcquire("a")).isTrue();
    }

    @Test
    void parallelAttemptsCannotPassTheLimit() {
        long allowed = IntStream.range(0, 500).parallel().filter(i -> throttle.tryAcquire("a")).count();

        assertThat(allowed).isEqualTo(LoginThrottle.MAX_ATTEMPTS);
    }

    @Test
    void theKeyIgnoresCaseAndSpacesInTheEmail() {
        assertThat(LoginThrottle.key(" A@Example.com ", "1.2.3.4"))
                .isEqualTo(LoginThrottle.key("a@example.com", "1.2.3.4"));
    }
}
