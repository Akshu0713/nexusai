package com.nexusai.ticket;

import com.nexusai.common.error.ApiException;
import com.nexusai.ticket.TicketDtos.CreateTicketRequest;
import com.nexusai.ticket.TicketDtos.TicketResponse;
import com.nexusai.ticket.TicketDtos.UpdateTicketStatusRequest;
import com.nexusai.user.PageResponse;
import com.nexusai.user.User;
import com.nexusai.user.UserRepository;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** All ticket rules live here, so the AI tool added later goes through the same checks as the REST API. */
@Service
@Transactional(readOnly = true)
public class TicketService {

    private final TicketRepository tickets;
    private final Clock clock;

    private final UserRepository users;

    public TicketService(TicketRepository tickets, UserRepository users, Clock clock) {
        this.users = users;
        this.tickets = tickets;
        this.clock = clock;
    }

    @Transactional
    public TicketResponse create(UUID requesterId, CreateTicketRequest request) {
        return createFromAction(requesterId, request, null);
    }

    @Transactional
    public TicketResponse createFromAction(UUID requesterId, CreateTicketRequest request, UUID actionId) {
        Ticket ticket = new Ticket(requesterId, request.title().strip(), request.description().strip(),
                request.priority(), clock.instant());
        ticket.linkAction(actionId);
        return TicketResponse.from(tickets.saveAndFlush(ticket));
    }

    /** Someone else's ticket is reported as missing, not forbidden, so IDs cannot be probed. */
    public TicketResponse get(Long id, UUID callerId, boolean admin) {
        var found = admin ? tickets.findById(id) : tickets.findByIdAndRequesterId(id, callerId);
        return found.map(TicketResponse::from).orElseThrow(TicketService::notFound);
    }

    public PageResponse<TicketResponse> listOwn(UUID requesterId, TicketStatus status, Pageable pageable) {
        checkSort(pageable);
        Page<Ticket> page = status == null
                ? tickets.findByRequesterId(requesterId, pageable)
                : tickets.findByRequesterIdAndStatus(requesterId, status, pageable);
        return PageResponse.from(page.map(TicketResponse::from));
    }

    public PageResponse<TicketResponse> listAll(TicketStatus status, Pageable pageable) {
        checkSort(pageable);
        Page<Ticket> page = status == null ? tickets.findAll(pageable) : tickets.findByStatus(status, pageable);
        // One query for the whole page, not one per ticket.
        Map<UUID, User> requesters = users
                .findAllById(page.stream().map(Ticket::getRequesterId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(User::getId, Function.identity()));
        return PageResponse.from(page.map(ticket -> {
            User user = requesters.get(ticket.getRequesterId());   // always present: users are never deleted
            return TicketResponse.from(ticket).raisedBy(user.getFullName(), user.getEmail());
        }));
    }

    @Transactional
    public TicketResponse updateStatus(Long id, UpdateTicketStatusRequest request) {
        Ticket ticket = tickets.findById(id).orElseThrow(TicketService::notFound);
        if (ticket.getVersion() != request.version()) {
            throw new ApiException(HttpStatus.CONFLICT, "The ticket was changed by someone else. Reload it.");
        }
        if (!ticket.getStatus().canMoveTo(request.status())) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Cannot move a ticket from " + ticket.getStatus() + " to " + request.status());
        }
        ticket.moveTo(request.status());
        // Flush now so the response carries the new version.
        return TicketResponse.from(tickets.saveAndFlush(ticket));
    }

    private static void checkSort(Pageable pageable) {
        if (pageable.getSort().stream().anyMatch(order -> !order.getProperty().equals("createdAt"))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Sortable fields: createdAt");
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "Ticket not found");
    }
}
