package com.nexusai.ticket;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** The requester is stored as an ID: nothing here needs the User object, so there is no lazy loading to manage. */
@Entity
@Table(name = "support_tickets")
public class Ticket {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "requester_id", nullable = false, updatable = false)
    private UUID requesterId;

    /** The confirmed AI draft this came from, if any. Unique, so one draft makes at most one ticket. */
    @Column(name = "action_id", updatable = false)
    private UUID actionId;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, columnDefinition = "text")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private TicketStatus status = TicketStatus.OPEN;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private TicketPriority priority;

    /** Optimistic lock: two admins editing the same ticket cannot silently overwrite each other. */
    @Version
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Ticket() {
    }

    public Ticket(UUID requesterId, String title, String description, TicketPriority priority, Instant createdAt) {
        this.requesterId = requesterId;
        this.title = title;
        this.description = description;
        this.priority = priority;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public UUID getRequesterId() { return requesterId; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public TicketStatus getStatus() { return status; }
    public TicketPriority getPriority() { return priority; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }

    void linkAction(UUID actionId) {
        this.actionId = actionId;
    }

    public void moveTo(TicketStatus next) {
        this.status = next;
    }
}
