package com.nexusai.chat;

import com.nexusai.chat.ChatDtos.AnswerResponse;
import com.nexusai.chat.ChatDtos.AskRequest;
import com.nexusai.chat.ChatDtos.MessageResponse;
import com.nexusai.chat.ChatDtos.SessionResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/chat/sessions")
public class ChatController {

    private final ChatService chat;

    public ChatController(ChatService chat) {
        this.chat = chat;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    SessionResponse create(@AuthenticationPrincipal Jwt jwt) {
        return chat.create(userId(jwt));
    }

    @GetMapping
    List<SessionResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return chat.list(userId(jwt));
    }

    @GetMapping("/{id}/messages")
    List<MessageResponse> history(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return chat.history(id, userId(jwt));
    }

    @PostMapping("/{id}/messages")
    AnswerResponse ask(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                       @Valid @RequestBody AskRequest request) {
        return chat.ask(id, userId(jwt), "ADMIN".equals(jwt.getClaimAsString("role")), request.question());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        chat.delete(id, userId(jwt));
    }

    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
