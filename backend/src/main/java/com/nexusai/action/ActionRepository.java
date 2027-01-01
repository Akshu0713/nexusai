package com.nexusai.action;

import com.nexusai.ticket.TicketDtos.CreateTicketRequest;
import com.nexusai.ticket.TicketPriority;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ActionRepository {

    private final JdbcTemplate jdbc;

    public ActionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID sessionId, UUID messageId, UUID userId, TicketDraft draft) {
        jdbc.update("""
                insert into pending_actions
                    (id, session_id, message_id, user_id, action_type, payload, status, expires_at)
                values (?, ?, ?, ?, 'CREATE_TICKET',
                        jsonb_build_object('title', ?::text, 'description', ?::text, 'priority', ?::text),
                        'PENDING', ?)
                """, draft.actionId(), sessionId, messageId, userId, draft.title(), draft.description(),
                draft.priority().name(), Timestamp.from(draft.expiresAt()));
    }

    public void log(UUID userId, UUID actionId, String title, String outcome, long durationMs, Instant now) {
        jdbc.update("""
                insert into tool_execution_logs
                    (id, user_id, action_id, tool_name, arguments, outcome, duration_ms, created_at)
                values (?, ?, ?, 'proposeTicket', jsonb_build_object('title', ?::text), ?, ?, ?)
                """, UUID.randomUUID(), userId, actionId, title, outcome, (int) durationMs, Timestamp.from(now));
    }

    public void logLookup(UUID userId, long ticketId, String outcome, long durationMs, Instant now) {
        jdbc.update("""
                insert into tool_execution_logs
                    (id, user_id, tool_name, arguments, outcome, duration_ms, created_at)
                values (?, ?, 'getTicketStatus', jsonb_build_object('ticketId', ?::bigint), ?, ?, ?)
                """, UUID.randomUUID(), userId, ticketId, outcome, (int) durationMs, Timestamp.from(now));
    }

    public boolean isOwner(UUID actionId, UUID userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from pending_actions where id = ? and user_id = ?)",
                Boolean.class, actionId, userId));
    }

    /**
     * Moves a live pending action to a final status. The check and the change are one statement,
     * so two simultaneous confirmations cannot both succeed.
     */
    public boolean close(UUID actionId, UUID userId, String status, Instant now) {
        return jdbc.update("""
                update pending_actions set status = ?
                where id = ? and user_id = ? and status = 'PENDING' and expires_at > ?
                """, status, actionId, userId, Timestamp.from(now)) == 1;
    }

    public Optional<CreateTicketRequest> payload(UUID actionId) {
        return jdbc.query("""
                select payload->>'title' as title, payload->>'description' as description,
                       payload->>'priority' as priority
                from pending_actions where id = ?
                """, (rs, n) -> new CreateTicketRequest(rs.getString("title"), rs.getString("description"),
                TicketPriority.valueOf(rs.getString("priority"))), actionId).stream().findFirst();
    }
}
