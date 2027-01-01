package com.nexusai.document;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Append-only history of sharing changes. Written in the same transaction as the change itself. */
@Repository
public class AccessAuditRepository {

    static final int PAGE = 50;

    private final JdbcTemplate jdbc;

    public AccessAuditRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Makes a second change to the same document wait, so the recorded "before" is true. */
    void lock(UUID documentId) {
        jdbc.queryForList("select id from documents where id = ? for update", documentId);
    }

    void record(UUID documentId, String title, UUID changedBy, Visibility before, Visibility after,
                Collection<UUID> added, Collection<UUID> removed, Instant at) {
        jdbc.update("""
                insert into document_access_changes (document_id, document_title, changed_by, old_visibility,
                    new_visibility, added_users, removed_users, created_at)
                values (?, ?, ?, ?, ?, string_to_array(?, ',')::uuid[], string_to_array(?, ',')::uuid[], ?)
                """, documentId, title, changedBy, before == null ? null : before.name(), after.name(),
                join(added), join(removed), Timestamp.from(at));
    }

    public List<Change> latest() {
        return jdbc.query("""
                select c.id, c.created_at, c.document_title, u.email as changed_by,
                       c.old_visibility, c.new_visibility,
                       array_to_string(array(select email from users where id = any(c.added_users)
                                             order by email), ',') as added,
                       array_to_string(array(select email from users where id = any(c.removed_users)
                                             order by email), ',') as removed
                from document_access_changes c join users u on u.id = c.changed_by
                order by c.id desc limit ?
                """, (rs, n) -> new Change(rs.getLong("id"), rs.getTimestamp("created_at").toInstant(),
                rs.getString("document_title"), rs.getString("changed_by"), rs.getString("old_visibility"),
                rs.getString("new_visibility"), emails(rs.getString("added")), emails(rs.getString("removed"))),
                PAGE);
    }

    private static String join(Collection<UUID> ids) {
        return ids.stream().map(UUID::toString).collect(Collectors.joining(","));
    }

    private static List<String> emails(String joined) {
        return joined.isEmpty() ? List.of() : List.of(joined.split(","));
    }

    public record Change(long id, Instant at, String document, String changedBy, String from, String to,
                         List<String> added, List<String> removed) {
    }
}
