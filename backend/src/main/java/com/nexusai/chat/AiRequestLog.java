package com.nexusai.chat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Timings for each answer. The question and answer text are not copied here. */
@Component
public class AiRequestLog {

    private final JdbcTemplate jdbc;
    private final String model;

    public AiRequestLog(JdbcTemplate jdbc, @Value("${app.ai.chat.model}") String model) {
        this.jdbc = jdbc;
        this.model = model;
    }

    /** llmMillis is null when nothing relevant was found and the model was not asked. */
    public void record(UUID messageId, long retrievalMillis, Long llmMillis, Instant at) {
        jdbc.update("""
                insert into ai_request_logs (id, message_id, model, retrieval_ms, llm_ms, created_at)
                values (?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), messageId, model, (int) retrievalMillis,
                llmMillis == null ? null : llmMillis.intValue(), Timestamp.from(at));
    }
}
