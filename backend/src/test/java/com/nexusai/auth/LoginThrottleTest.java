package com.nexusai.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.nexusai.TestContainersConfig;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
        "spring.datasource.password=unused-overridden-by-service-connection",
        "app.security.jwt.secret=dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0ISE=",
        "app.storage.dir=target/test-documents"
})
@Import(TestContainersConfig.class)
class LoginThrottleTest {

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
    private final Clock clock = new Clock() {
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
    };

    @Autowired JdbcTemplate jdbc;
    private LoginThrottle throttle;

    @BeforeEach
    void setUp() {
        jdbc.update("delete from login_attempts");
        throttle = new LoginThrottle(jdbc, clock);
    }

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
    void theCountSurvivesARestart() {
        useUp("a");

        assertThat(new LoginThrottle(jdbc, clock).tryAcquire("a")).isFalse();
    }

    @Test
    void theKeyIgnoresCaseAndSpacesInTheEmail() {
        assertThat(LoginThrottle.key(" A@Example.com ", "1.2.3.4"))
                .isEqualTo(LoginThrottle.key("a@example.com", "1.2.3.4"))
                .doesNotContain("example");
    }
}
