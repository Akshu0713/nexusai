package com.nexusai.document;

import com.nexusai.common.error.ApiException;
import com.nexusai.document.DocumentDtos.DocumentResponse;
import com.nexusai.document.DocumentDtos.UpdateAccessRequest;
import com.nexusai.user.PageResponse;
import com.nexusai.user.User;
import com.nexusai.user.UserRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/**
 * Transactions are explicit here: file system work must happen outside them,
 * because a database rollback cannot undo a file write or delete.
 */
@Service
public class DocumentService {

    private static final byte[] PDF_SIGNATURE = {'%', 'P', 'D', 'F', '-'};
    private static final long MAX_BYTES = 20L * 1024 * 1024;

    private final DocumentRepository documents;
    private final IngestionJobRepository jobs;
    private final UserRepository users;
    private final DocumentStorage storage;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final AccessAuditRepository audit;

    public DocumentService(DocumentRepository documents, IngestionJobRepository jobs, UserRepository users,
                           DocumentStorage storage, TransactionTemplate tx, Clock clock, AccessAuditRepository audit) {
        this.audit = audit;
        this.documents = documents;
        this.jobs = jobs;
        this.users = users;
        this.storage = storage;
        this.tx = tx;
        this.clock = clock;
    }

    public DocumentResponse upload(UUID ownerId, boolean admin, MultipartFile file, String title,
                                   DocumentCategory category, Visibility visibility) {
        if (visibility == Visibility.SHARED) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Upload as PRIVATE, then share it");
        }
        requireAdminForOrg(visibility, admin);
        byte[] content = readPdf(file);
        String sha256 = sha256(content);
        if (documents.existsByOwnerIdAndSha256(ownerId, sha256)) {
            throw new ApiException(HttpStatus.CONFLICT, "You have already uploaded this file");
        }
        String name = displayTitle(title, file.getOriginalFilename());
        String key = storage.save(content);
        try {
            return tx.execute(status -> {
                Document saved = documents.saveAndFlush(new Document(ownerId, name, key, sha256,
                        content.length, category, visibility, clock.instant()));
                jobs.save(new IngestionJob(saved.getId(), clock.instant()));
                if (visibility == Visibility.ORG) {   // shared with everyone from the start
                    audit.record(saved.getId(), name, ownerId, null, visibility, Set.of(), Set.of(), clock.instant());
                }
                return DocumentResponse.from(saved);
            });
        } catch (RuntimeException e) {
            storage.delete(key);   // no row, so do not keep the file
            throw e;
        }
    }

    public PageResponse<DocumentResponse> list(UUID callerId, Pageable pageable) {
        checkSort(pageable);
        return PageResponse.from(documents.findReadable(callerId, pageable).map(DocumentResponse::from));
    }

    /** For administration only: metadata of every document. It grants no access to content. */
    public PageResponse<DocumentResponse> listAll(Pageable pageable) {
        checkSort(pageable);
        return PageResponse.from(documents.findAll(pageable).map(DocumentResponse::from));
    }

    public DocumentResponse get(UUID id, UUID callerId) {
        return documents.findReadableById(id, callerId)
                .map(DocumentResponse::from)
                .orElseThrow(DocumentService::notFound);
    }

    public DocumentResponse updateAccess(UUID id, UUID callerId, boolean admin, UpdateAccessRequest request) {
        return tx.execute(status -> {
            audit.lock(id);
            Document document = manageable(id, callerId, admin);
            requireAdminForOrg(request.visibility(), admin);
            Set<UUID> grantees = Set.of();
            if (request.visibility() == Visibility.SHARED) {
                if (request.userEmails() == null || request.userEmails().isEmpty()) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "SHARED needs at least one user email");
                }
                grantees = request.userEmails().stream().map(this::userId).collect(Collectors.toSet());
            }
            Visibility before = document.getVisibility();
            Set<UUID> old = document.getSharedWith();
            document.changeAccess(request.visibility(), grantees);
            Set<UUID> added = minus(grantees, old);
            Set<UUID> removed = minus(old, grantees);
            if (before != request.visibility() || !added.isEmpty() || !removed.isEmpty()) {
                audit.record(id, document.getTitle(), callerId, before, request.visibility(), added, removed,
                        clock.instant());
            }
            return DocumentResponse.from(document);
        });
    }

    private static Set<UUID> minus(Set<UUID> from, Set<UUID> other) {
        return from.stream().filter(user -> !other.contains(user)).collect(Collectors.toSet());
    }

    public DocumentResponse reindex(UUID id, UUID callerId, boolean admin) {
        return tx.execute(status -> {
            Document document = manageable(id, callerId, admin);
            if (jobs.existsByDocumentIdAndStatusIn(id, Set.of("PENDING", "RUNNING"))) {
                throw new ApiException(HttpStatus.CONFLICT, "This document is already being processed");
            }
            jobs.save(new IngestionJob(id, clock.instant()));
            document.markPending();
            return DocumentResponse.from(document);
        });
    }

    public void delete(UUID id, UUID callerId, boolean admin) {
        String key = tx.execute(status -> {
            Document document = manageable(id, callerId, admin);
            documents.delete(document);   // jobs, chunks and grants cascade in the database
            return document.getStorageKey();
        });
        storage.delete(key);
    }

    /** 404 if the caller cannot even see it; 403 if they can see it but may not change it. */
    private Document manageable(UUID id, UUID callerId, boolean admin) {
        Document document = (admin ? documents.findById(id) : documents.findReadableById(id, callerId))
                .orElseThrow(DocumentService::notFound);
        if (!admin && !document.getOwnerId().equals(callerId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Only the owner or an admin can change this document");
        }
        return document;
    }

    private UUID userId(String email) {
        return users.findByEmail(email.strip().toLowerCase(Locale.ROOT))
                .map(User::getId)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "No user with email " + email));
    }

    private static void requireAdminForOrg(Visibility visibility, boolean admin) {
        if (visibility == Visibility.ORG && !admin) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Only an admin can make a document organisation-wide");
        }
    }

    /** Checks the bytes, because the file name and content type are whatever the client claims. */
    private static byte[] readPdf(MultipartFile file) {
        if (file.getSize() > MAX_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "The file is larger than 20 MB");
        }
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the upload", e);
        }
        if (content.length < PDF_SIGNATURE.length
                || !Arrays.equals(content, 0, PDF_SIGNATURE.length, PDF_SIGNATURE, 0, PDF_SIGNATURE.length)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Only PDF files are accepted");
        }
        return content;
    }

    private static String displayTitle(String title, String fileName) {
        String value = title != null && !title.isBlank() ? title : fileName;
        if (value == null || value.isBlank()) {
            value = "Untitled";
        }
        value = value.strip();
        return value.length() > 255 ? value.substring(0, 255) : value;
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void checkSort(Pageable pageable) {
        if (pageable.getSort().stream()
                .anyMatch(order -> !Set.of("createdAt", "title").contains(order.getProperty()))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Sortable fields: createdAt, title");
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "Document not found");
    }
}
