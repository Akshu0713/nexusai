package com.nexusai.admin;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Read-only counts for the dashboard. Every query is fixed text, with no user input. */
@Repository
public class AdminRepository {

    private final JdbcTemplate jdbc;

    public AdminRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Stats stats() {
        return jdbc.queryForObject("""
                select (select count(*) from users) as users,
                       (select count(*) from chat_messages where role = 'USER') as questions,
                       (select count(*) from ai_request_logs) as answers,
                       (select count(*) from ai_request_logs where llm_ms is null) as without_model,
                       (select round(avg(retrieval_ms)) from ai_request_logs) as retrieval_ms,
                       (select round(avg(llm_ms)) from ai_request_logs) as llm_ms
                """, (rs, n) -> new Stats(
                rs.getLong("users"),
                grouped("select status, count(*) from documents group by status"),
                grouped("select status, count(*) from support_tickets group by status"),
                // Current state of each draft. The tool log only records that one was proposed.
                grouped("select case when status = 'PENDING' and expires_at <= now() then 'EXPIRED' else status end,"
                        + " count(*) from pending_actions where action_type = 'CREATE_TICKET' group by 1"),
                rs.getLong("questions"),
                rs.getLong("answers"),
                rs.getLong("without_model"),
                whole(rs.getBigDecimal("retrieval_ms")),
                whole(rs.getBigDecimal("llm_ms"))));
    }

    private static Long whole(BigDecimal value) {
        return value == null ? null : value.longValue();
    }

    private Map<String, Long> grouped(String sql) {
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbc.query(sql + " order by 1", rs -> {
            counts.put(rs.getString(1), rs.getLong(2));
        });
        return counts;
    }

    /** Averages are null until something has been measured. */
    public record Stats(long users, Map<String, Long> documents, Map<String, Long> tickets,
                        Map<String, Long> ticketDrafts, long questions, long answers,
                        long answeredWithoutModel, Long averageRetrievalMs, Long averageModelMs) {
    }
}
