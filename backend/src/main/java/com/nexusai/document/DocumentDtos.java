package com.nexusai.document;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public final class DocumentDtos {

    private DocumentDtos() {
    }

    public record UpdateAccessRequest(@NotNull Visibility visibility,
                                      @Size(max = 50) Set<@Email String> userEmails) {
    }

    /** The storage key and hash are internal and never leave the server. */
    public record DocumentResponse(UUID id, UUID ownerId, String title, DocumentCategory category,
                                   Visibility visibility, DocumentStatus status, long sizeBytes,
                                   Instant createdAt) {

        static DocumentResponse from(Document d) {
            return new DocumentResponse(d.getId(), d.getOwnerId(), d.getTitle(), d.getCategory(),
                    d.getVisibility(), d.getStatus(), d.getSizeBytes(), d.getCreatedAt());
        }
    }
}
