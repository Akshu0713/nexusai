package com.nexusai.ingestion;

import com.nexusai.ai.EmbeddingProperties;
import com.nexusai.document.DocumentStorage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Turns a queued document into searchable passages. Slow work happens outside any transaction. */
@Service
public class IngestionWorker {

    private static final Logger log = LoggerFactory.getLogger(IngestionWorker.class);
    private static final int MAX_ATTEMPTS = 3;
    private static final int BATCH = 16;

    /**
     * One atomic statement. SKIP LOCKED stops two workers taking the same job, and a job left
     * RUNNING by a crashed process is picked up again after ten minutes.
     */
    private static final String CLAIM = """
            update ingestion_jobs set status = 'RUNNING', attempts = attempts + 1, locked_at = now()
            where id = (select id from ingestion_jobs
                        where status = 'PENDING'
                           or (status = 'RUNNING' and locked_at < now() - interval '10 minutes')
                        order by created_at
                        for update skip locked
                        limit 1)
            returning id, document_id, attempts
            """;

    private record Job(UUID id, UUID documentId, int attempts) {
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final DocumentStorage storage;
    private final PdfTextExtractor extractor;
    private final Chunker chunker;
    private final Embedder embedder;
    private final EmbeddingProperties embedding;

    public IngestionWorker(JdbcTemplate jdbc, TransactionTemplate tx, DocumentStorage storage,
                           PdfTextExtractor extractor, Chunker chunker, Embedder embedder,
                           EmbeddingProperties embedding) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.storage = storage;
        this.extractor = extractor;
        this.chunker = chunker;
        this.embedder = embedder;
        this.embedding = embedding;
    }

    /** Processes at most one job. Returns false when the queue is empty. */
    public boolean processNext() {
        List<Job> claimed = jdbc.query(CLAIM, (rs, n) -> new Job(rs.getObject("id", UUID.class),
                rs.getObject("document_id", UUID.class), rs.getInt("attempts")));
        if (claimed.isEmpty()) {
            return false;
        }
        Job job = claimed.get(0);
        try {
            index(job);
        } catch (IOException e) {
            fail(job, e, true);    // a broken PDF will not get better on retry
        } catch (RuntimeException e) {
            fail(job, e, job.attempts() >= MAX_ATTEMPTS);   // e.g. Ollama is not running
        }
        return true;
    }

    private void index(Job job) throws IOException {
        jdbc.update("update documents set status = 'PROCESSING' where id = ?", job.documentId());
        String key = jdbc.queryForObject("select storage_key from documents where id = ?",
                String.class, job.documentId());

        List<String> pages = extractor.pages(storage.read(key));
        List<Chunk> chunks = new ArrayList<>();
        for (int i = 0; i < pages.size(); i++) {
            chunks.addAll(chunker.split(i + 1, pages.get(i)));
        }
        if (chunks.isEmpty()) {
            throw new IOException("No text found. Scanned PDFs are not supported.");
        }

        List<float[]> vectors = new ArrayList<>();
        for (int from = 0; from < chunks.size(); from += BATCH) {
            List<Chunk> batch = chunks.subList(from, Math.min(from + BATCH, chunks.size()));
            vectors.addAll(embedder.embedDocuments(batch.stream().map(Chunk::content).toList()));
        }

        tx.executeWithoutResult(status -> {
            jdbc.update("delete from document_chunks where document_id = ?", job.documentId());
            for (int i = 0; i < chunks.size(); i++) {
                jdbc.update("""
                        insert into document_chunks
                            (id, document_id, chunk_index, page_number, content, embedding, embedding_model)
                        values (?, ?, ?, ?, ?, ?::vector, ?)
                        """, UUID.randomUUID(), job.documentId(), i, chunks.get(i).pageNumber(),
                        chunks.get(i).content(), Arrays.toString(vectors.get(i)), embedding.model());
            }
            jdbc.update("update documents set status = 'READY' where id = ?", job.documentId());
            jdbc.update("update ingestion_jobs set status = 'DONE', last_error = null where id = ?", job.id());
        });
        log.info("Indexed document {} into {} passages", job.documentId(), chunks.size());
    }

    private void fail(Job job, Exception e, boolean permanent) {
        log.warn("Ingestion of document {} failed (attempt {}): {}", job.documentId(), job.attempts(), e.toString());
        String next = permanent ? "FAILED" : "PENDING";
        tx.executeWithoutResult(status -> {
            jdbc.update("update ingestion_jobs set status = ?, last_error = ? where id = ?",
                    next, e.toString(), job.id());
            jdbc.update("update documents set status = ? where id = ?", next, job.documentId());
        });
    }
}
