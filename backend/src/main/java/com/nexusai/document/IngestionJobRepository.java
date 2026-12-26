package com.nexusai.document;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IngestionJobRepository extends JpaRepository<IngestionJob, UUID> {

    boolean existsByDocumentIdAndStatusIn(UUID documentId, java.util.Collection<String> statuses);
}
