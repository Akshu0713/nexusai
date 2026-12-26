package com.nexusai.retrieval;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SearchRepository {

    /** "May read", in SQL, on documents aliased d. Takes the user ID twice. Matches DocumentRepository.READABLE. */
    public static final String READABLE = """
            (d.owner_id = ?
             or d.visibility = 'ORG'
             or (d.visibility = 'SHARED' and exists (
                  select 1 from document_permissions p where p.document_id = d.id and p.user_id = ?)))
            """;

    /** The permission rule is part of the query, so a passage the caller may not read is never loaded. */
    private static final String SEARCH = """
            select d.id, c.id as chunk_id, d.title, c.page_number, c.content,
                   1 - (c.embedding <=> ?::vector) as score
            from document_chunks c
            join documents d on d.id = c.document_id
            where d.status = 'READY'
              and c.embedding_model = ?
              and
            """ + READABLE + """
            order by c.embedding <=> ?::vector
            limit ?
            """;

    private final JdbcTemplate jdbc;

    public SearchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Passage> search(UUID userId, float[] query, String model, int limit) {
        String vector = Arrays.toString(query);
        return jdbc.query(SEARCH, (rs, n) -> new Passage(rs.getObject("id", UUID.class),
                        rs.getObject("chunk_id", UUID.class), rs.getString("title"),
                        rs.getInt("page_number"), rs.getString("content"), rs.getDouble("score")),
                vector, model, userId, userId, vector, limit);
    }
}
