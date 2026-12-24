package com.nexusai.ai;

import java.util.List;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Refuses to start if the configured embedding model cannot work with the stored vectors.
 * Two models with the same dimension still produce incompatible vectors, so both are checked.
 */
@Component
public class EmbeddingSchemaValidator implements ApplicationRunner {

    private final JdbcTemplate jdbc;
    private final EmbeddingProperties properties;

    public EmbeddingSchemaValidator(JdbcTemplate jdbc, EmbeddingProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        String columnType = jdbc.queryForObject("""
                SELECT format_type(atttypid, atttypmod) FROM pg_attribute
                WHERE attrelid = 'document_chunks'::regclass AND attname = 'embedding'""", String.class);
        String expected = "vector(" + properties.dimensions() + ")";
        if (!expected.equals(columnType)) {
            throw new IllegalStateException("Embedding dimension mismatch: configured " + expected
                    + " but the column is " + columnType + ". Add a migration and re-index.");
        }
        List<String> otherModels = jdbc.queryForList(
                "SELECT DISTINCT embedding_model FROM document_chunks WHERE embedding_model <> ?",
                String.class, properties.model());
        if (!otherModels.isEmpty()) {
            throw new IllegalStateException("Stored vectors come from " + otherModels
                    + " but the configured model is " + properties.model() + ". Re-index first.");
        }
    }
}
