package com.nexusai.ticket;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public final class TicketDtos {

    private TicketDtos() {
    }

    /** No requester or status field: the client cannot set what it must not control. */
    public record CreateTicketRequest(
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 4000) String description,
            @NotNull TicketPriority priority) {
    }

    /** The version is the one the admin last read. A stale one is rejected. */
    public record UpdateTicketStatusRequest(@NotNull TicketStatus status, @NotNull Long version) {
    }

    /** requesterName and requesterEmail are filled only in the administrators' list. */
    public record TicketResponse(Long id, UUID requesterId, String title, String description,
                                 TicketStatus status, TicketPriority priority, long version, Instant createdAt,
                                 String requesterName, String requesterEmail) {

        static TicketResponse from(Ticket t) {
            return new TicketResponse(t.getId(), t.getRequesterId(), t.getTitle(), t.getDescription(),
                    t.getStatus(), t.getPriority(), t.getVersion(), t.getCreatedAt(), null, null);
        }

        TicketResponse raisedBy(String name, String email) {
            return new TicketResponse(id, requesterId, title, description, status, priority, version, createdAt,
                    name, email);
        }
    }
}
