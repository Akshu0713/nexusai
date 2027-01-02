package com.nexusai.chat;

import com.nexusai.action.TicketDraft;
import com.nexusai.ticket.TicketPriority;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ChatDtos {

    private ChatDtos() {
    }

    public record AskRequest(@NotBlank @Size(max = 1000) String question) {
    }

    public record SessionResponse(UUID id, String title, Instant updatedAt) {
    }

    public record Citation(int number, UUID documentId, String title, int pageNumber, String snippet) {
    }

    /**
     * grounded is false when the answer is not based on any passage.
     * searchedFor is the rewritten follow-up, or null when the question was used as typed.
     */
    public record AnswerResponse(String answer, boolean grounded, List<Citation> citations,
                                 TicketDraft ticketDraft, String searchedFor) {
    }

    /** status is PENDING, CONFIRMED, CANCELLED or EXPIRED. ticketId is set once a ticket was created. */
    public record DraftState(UUID actionId, String title, String description, TicketPriority priority,
                             Instant expiresAt, String status, Long ticketId) {
    }

    /**
     * draft is the ticket draft proposed with this answer, or null.
     * hidden means content is a notice in place of an answer the caller may no longer read.
     */
    public record MessageResponse(String role, String content, Instant createdAt, List<Citation> citations,
                                  DraftState draft, boolean hidden) {
    }
}
