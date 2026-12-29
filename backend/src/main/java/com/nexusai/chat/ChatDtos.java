package com.nexusai.chat;

import com.nexusai.action.TicketDraft;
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

    public record MessageResponse(String role, String content, Instant createdAt, List<Citation> citations) {
    }
}
