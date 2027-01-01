package com.nexusai.action;

import com.nexusai.common.error.ApiException;
import com.nexusai.ticket.TicketDtos.CreateTicketRequest;
import com.nexusai.ticket.TicketDtos.TicketResponse;
import com.nexusai.ticket.TicketService;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The only path from an AI proposal to a real change, and only the user can take it. */
@Service
public class ActionService {

    private static final Duration LIFETIME = Duration.ofMinutes(15);

    private final ActionRepository actions;
    private final TicketService tickets;
    private final Clock clock;

    public ActionService(ActionRepository actions, TicketService tickets, Clock clock) {
        this.actions = actions;
        this.tickets = tickets;
        this.clock = clock;
    }

    @Transactional
    public TicketDraft propose(UUID sessionId, UUID messageId, UUID userId, CreateTicketRequest content,
                               long durationMs) {
        TicketDraft draft = new TicketDraft(UUID.randomUUID(), content.title(), content.description(),
                content.priority(), clock.instant().plus(LIFETIME));
        actions.insert(sessionId, messageId, userId, draft);
        actions.log(userId, draft.actionId(), draft.title(), "PROPOSED", durationMs, clock.instant());
        return draft;
    }

    public void recordNoProposal(UUID userId, long durationMs) {
        actions.log(userId, null, "", "NOT_CALLED", durationMs, clock.instant());
    }

    public void recordLookup(UUID userId, long ticketId, String outcome, long durationMs) {
        actions.logLookup(userId, ticketId, outcome, durationMs, clock.instant());
    }

    /** edits replaces the drafted text when the user corrected it; null keeps the draft. */
    @Transactional
    public TicketResponse confirm(UUID actionId, UUID userId, CreateTicketRequest edits) {
        claim(actionId, userId, "CONFIRMED");
        CreateTicketRequest content = edits != null ? edits : actions.payload(actionId).orElseThrow();
        return tickets.createFromAction(userId, content, actionId);
    }

    @Transactional
    public void cancel(UUID actionId, UUID userId) {
        claim(actionId, userId, "CANCELLED");
    }

    private void claim(UUID actionId, UUID userId, String status) {
        if (!actions.isOwner(actionId, userId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Draft not found");
        }
        if (!actions.close(actionId, userId, status, clock.instant())) {
            throw new ApiException(HttpStatus.CONFLICT, "This draft was already used, cancelled or has expired");
        }
    }
}
