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
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ChatRepository {

    static final String HIDDEN_ANSWER =
            "This answer is hidden because you no longer have access to a document it was based on.";

    /**
     * True when message m was written from a document the user can no longer read, or that was deleted.
     * Older answers have no source list, so their citations are checked as well. Takes the user ID four times.
     */
    private static final String HIDDEN = """
            (exists (select 1 from unnest(m.source_documents) as s(document_id)
                     where not exists (select 1 from documents d where d.id = s.document_id and
            """ + SearchRepository.READABLE + """
            ))
             or exists (select 1 from message_citations c
                        where c.message_id = m.id
                          and not exists (select 1 from documents d where d.id = c.document_id and
            """ + SearchRepository.READABLE + """
            )))
            """;

    /** An earlier answer that may be shown to the model again, with the documents it came from. */
    record EarlierAnswer(String content, List<UUID> documents) {
    }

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

    /** An answer written by the model, remembering which documents it had in front of it. */
    UUID addAnswer(UUID sessionId, String content, Collection<UUID> documents, Instant at) {
        UUID id = addMessage(sessionId, "ASSISTANT", content, at);
        jdbc.update("update chat_messages set source_documents = string_to_array(?, ',')::uuid[] where id = ?",
                documents.stream().map(UUID::toString).collect(Collectors.joining(",")), id);
        return id;
    }

    /**
     * The last reply, if it came from documents and the user can still read every one of them.
     * An older answer is never used instead: "the second point" means the latest reply.
     */
    Optional<EarlierAnswer> lastReadableAnswer(UUID sessionId, UUID userId) {
        String sql = """
                select m.content, array_to_string(m.source_documents, ',') as documents,
                       coalesce(cardinality(m.source_documents), 0) > 0 and not
                """ + HIDDEN + """
                as usable
                from chat_messages m
                where m.session_id = ? and m.role = 'ASSISTANT'
                order by m.created_at desc limit 1
                """;
        return jdbc.query(sql, (rs, n) -> !rs.getBoolean("usable") ? null
                        : new EarlierAnswer(rs.getString("content"),
                        Arrays.stream(rs.getString("documents").split(",")).map(UUID::fromString).toList()),
                userId, userId, userId, userId, sessionId).stream().filter(Objects::nonNull).findFirst();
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

    /** The user's own messages, newest first. */
    public List<String> recentQuestions(UUID sessionId, int limit) {
        return jdbc.queryForList("""
                select content from chat_messages
                where session_id = ? and role = 'USER' order by created_at desc limit ?
                """, String.class, sessionId, limit);
    }

    /** Access is re-checked on every read: losing it hides the answer and its snippets. */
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
        String messages = """
                select m.id, m.role, m.content, m.created_at, m.role = 'ASSISTANT' and
                """ + HIDDEN + """
                as hidden
                from chat_messages m
                where m.session_id = ? order by m.created_at
                """;
        return jdbc.query(messages, (rs, n) -> {
            UUID id = rs.getObject("id", UUID.class);
            boolean hidden = rs.getBoolean("hidden");
            return new MessageResponse(rs.getString("role"), hidden ? HIDDEN_ANSWER : rs.getString("content"),
                    rs.getTimestamp("created_at").toInstant(),
                    hidden ? List.of() : citations.getOrDefault(id, List.of()), drafts.get(id), hidden);
        }, userId, userId, userId, userId, sessionId);
    }
}
