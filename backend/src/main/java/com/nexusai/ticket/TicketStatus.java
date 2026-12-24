package com.nexusai.ticket;

import java.util.Set;

/** The allowed lifecycle lives here, so no caller can invent its own transition. */
public enum TicketStatus {
    OPEN, IN_PROGRESS, RESOLVED, CLOSED;

    public boolean canMoveTo(TicketStatus next) {
        Set<TicketStatus> allowed = switch (this) {
            case OPEN -> Set.of(IN_PROGRESS, RESOLVED, CLOSED);
            case IN_PROGRESS -> Set.of(OPEN, RESOLVED);
            case RESOLVED -> Set.of(IN_PROGRESS, CLOSED);
            case CLOSED -> Set.of();
        };
        return allowed.contains(next);
    }
}
