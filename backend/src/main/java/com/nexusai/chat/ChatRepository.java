package com.nexusai.chat;

import com.nexusai.chat.ChatDtos.Citation;
import com.nexusai.chat.ChatDtos.DraftState;
import com.nexusai.chat.ChatDtos.MessageResponse;
import com.nexusai.chat.ChatDtos.SessionResponse;
import com.nexusai.retrieval.SearchRepository;
import com.nexusai.ticket.TicketPriority;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ChatRepository {

    private final JdbcTemplate jdbc;

    public ChatRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public SessionResponse create(UUID userId, Instant now) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into chat_sessions (id, user_id, title, updated_at) values (?, ?, 'New chat', ?)",
                id, userId, Timestamp.from(now));
        return new SessionResponse(id, "New chat", now);
    }

    public List<SessionResponse> list(UUID userId) {
        return jdbc.query("""
                select id, title, updated_at from chat_sessions
                where user_id = ? order by updated_at desc limit 50
                """, (rs, n) -> new SessionResponse(rs.getObject("id", UUID.class), rs.getString("title"),
                rs.getTimestamp("updated_at").toInstant()), userId);
    }

    /** Ownership is part of the lookup: another user's session does not exist for the caller. */
    public boolean isOwner(UUID sessionId, UUID userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from chat_sessions where id = ? and user_id = ?)",
                Boolean.class, sessionId, userId));
    }

    public void delete(UUID sessionId) {
        jdbc.update("delete from chat_sessions where id = ?", sessionId);
    }

    public UUID addMessage(UUID sessionId, String role, String content, Instant at) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into chat_messages (id, session_id, role, content, created_at) values (?, ?, ?, ?, ?)",
                id, sessionId, role, content, Timestamp.from(at));
        return id;
    }

    public void addCitation(UUID messageId, UUID chunkId, Citation c) {
        // Selecting from document_chunks keeps the insert safe if the document was deleted meanwhile.
        jdbc.update("""
                insert into message_citations
                    (id, message_id, chunk_id, document_id, page_number, snippet, number)
                select ?, ?, id, document_id, ?, ?, ? from document_chunks where id = ?
                """, UUID.randomUUID(), messageId, c.pageNumber(), c.snippet(), c.number(), chunkId);
    }

    /** The first question becomes the title. */
    public void touch(UUID sessionId, String question, Instant now) {
        String title = question.length() > 200 ? question.substring(0, 200) : question;
        jdbc.update("""
                update chat_sessions set updated_at = ?,
                    title = case when title = 'New chat' then ? else title end
                where id = ?
                """, Timestamp.from(now), title, sessionId);
    }

    /** The user's own messages, newest first. Answers are deliberately not returned. */
    public List<String> recentQuestions(UUID sessionId, int limit) {
        return jdbc.queryForList("""
                select content from chat_messages
                where session_id = ? and role = 'USER' order by created_at desc limit ?
                """, String.class, sessionId, limit);
    }

    /** Citations are re-checked on every read: losing access to a document also hides its snippets. */
    public List<MessageResponse> history(UUID sessionId, UUID userId, Instant now) {
        Map<UUID, DraftState> drafts = new HashMap<>();
        jdbc.query("""
                select a.message_id, a.id, a.payload->>'title' as title, a.payload->>'description' as description,
                       a.payload->>'priority' as priority, a.expires_at, t.id as ticket_id,
                       case when a.status = 'PENDING' and a.expires_at <= ? then 'EXPIRED' else a.status end as state
                from pending_actions a
                join chat_messages m on m.id = a.message_id
                left join support_tickets t on t.action_id = a.id
                where m.session_id = ? and a.user_id = ?
                """, rs -> {
            drafts.put(rs.getObject("message_id", UUID.class), new DraftState(rs.getObject("id", UUID.class),
                    rs.getString("title"), rs.getString("description"),
                    TicketPriority.valueOf(rs.getString("priority")), rs.getTimestamp("expires_at").toInstant(),
                    rs.getString("state"), rs.getObject("ticket_id", Long.class)));
        }, Timestamp.from(now), sessionId, userId);
        Map<UUID, List<Citation>> citations = new HashMap<>();
        jdbc.query("""
                select c.message_id, c.number, c.document_id, d.title, c.page_number, c.snippet
                from message_citations c
                join chat_messages m on m.id = c.message_id
                join documents d on d.id = c.document_id
                where m.session_id = ? and
                """ + SearchRepository.READABLE + " order by c.number", rs -> {
            citations.computeIfAbsent(rs.getObject("message_id", UUID.class), k -> new ArrayList<>())
                    .add(new Citation(rs.getInt("number"), rs.getObject("document_id", UUID.class),
                            rs.getString("title"), rs.getInt("page_number"), rs.getString("snippet")));
        }, sessionId, userId, userId);
        return jdbc.query("""
                select id, role, content, created_at from chat_messages
                where session_id = ? order by created_at
                """, (rs, n) -> new MessageResponse(rs.getString("role"), rs.getString("content"),
                rs.getTimestamp("created_at").toInstant(),
                citations.getOrDefault(rs.getObject("id", UUID.class), List.of()),
                drafts.get(rs.getObject("id", UUID.class))), sessionId);
    }
}
