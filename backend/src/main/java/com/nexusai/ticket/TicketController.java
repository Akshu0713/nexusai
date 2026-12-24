package com.nexusai.ticket;

import com.nexusai.ticket.TicketDtos.CreateTicketRequest;
import com.nexusai.ticket.TicketDtos.TicketResponse;
import com.nexusai.ticket.TicketDtos.UpdateTicketStatusRequest;
import com.nexusai.user.PageResponse;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Paths under /admin are restricted to ADMIN by SecurityConfig. */
@RestController
@RequestMapping("/api/v1")
public class TicketController {

    private final TicketService tickets;

    public TicketController(TicketService tickets) {
        this.tickets = tickets;
    }

    @PostMapping("/tickets")
    ResponseEntity<TicketResponse> create(@AuthenticationPrincipal Jwt jwt,
                                          @Valid @RequestBody CreateTicketRequest request) {
        TicketResponse created = tickets.create(userId(jwt), request);
        return ResponseEntity.created(URI.create("/api/v1/tickets/" + created.id())).body(created);
    }

    @GetMapping("/tickets")
    PageResponse<TicketResponse> listOwn(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) TicketStatus status,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return tickets.listOwn(userId(jwt), status, pageable);
    }

    @GetMapping("/tickets/{id}")
    TicketResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return tickets.get(id, userId(jwt), "ADMIN".equals(jwt.getClaimAsString("role")));
    }

    @GetMapping("/admin/tickets")
    PageResponse<TicketResponse> listAll(
            @RequestParam(required = false) TicketStatus status,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return tickets.listAll(status, pageable);
    }

    @PatchMapping("/admin/tickets/{id}")
    TicketResponse updateStatus(@PathVariable Long id, @Valid @RequestBody UpdateTicketStatusRequest request) {
        return tickets.updateStatus(id, request);
    }

    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
