package com.nexusai.document;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DocumentRepository extends JpaRepository<Document, UUID> {

    /** The single definition of "may read". The same rule must be repeated in the retrieval SQL later. */
    String READABLE = """
            (d.ownerId = :userId
             or d.visibility = com.nexusai.document.Visibility.ORG
             or (d.visibility = com.nexusai.document.Visibility.SHARED and :userId member of d.sharedWith))
            """;

    @Query("select d from Document d where " + READABLE)
    Page<Document> findReadable(@Param("userId") UUID userId, Pageable pageable);

    @Query("select d from Document d where d.id = :id and " + READABLE)
    Optional<Document> findReadableById(@Param("id") UUID id, @Param("userId") UUID userId);

    boolean existsByOwnerIdAndSha256(UUID ownerId, String sha256);
}
