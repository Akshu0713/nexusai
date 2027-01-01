package com.nexusai.auth;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Allows a few sign-in attempts per email and address in each window. An attempt is counted
 * before the password is checked, so parallel guesses cannot all slip under the limit.
 * Counts are in the database, so a restart does not reset them.
 */
@Component
class LoginThrottle {

    static final int MAX_ATTEMPTS = 5;
    static final Duration WINDOW = Duration.ofMinutes(15);

    private final JdbcTemplate jdbc;
    private final Clock clock;

    LoginThrottle(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    static String key(String email, String address) {
        return AuthService.sha256(email.strip().toLowerCase(Locale.ROOT) + "|" + address);
    }

    boolean tryAcquire(String key) {
        Instant now = clock.instant();
        Timestamp current = Timestamp.from(now);
        jdbc.update("delete from login_attempts where window_ends <= ?", current);
        // One statement, so the database serialises attempts for one key.
        Integer attempts = jdbc.queryForObject("""
                insert into login_attempts as a (key_hash, attempts, window_ends) values (?, 1, ?)
                on conflict (key_hash) do update set
                    attempts = case when a.window_ends <= ? then 1 else a.attempts + 1 end,
                    window_ends = case when a.window_ends <= ? then excluded.window_ends else a.window_ends end
                returning attempts
                """, Integer.class, key, Timestamp.from(now.plus(WINDOW)), current, current);
        return attempts != null && attempts <= MAX_ATTEMPTS;
    }

    void succeeded(String key) {
        jdbc.update("delete from login_attempts where key_hash = ?", key);
    }
}
