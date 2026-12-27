package com.nexusai.action;

import com.nexusai.ticket.TicketPriority;
import java.time.Instant;
import java.util.UUID;

/** A proposal only. No ticket exists until the user confirms it. */
public record TicketDraft(UUID actionId, String title, String description, TicketPriority priority,
                          Instant expiresAt) {
}
