package com.nexusai.chat;

import com.nexusai.ticket.TicketDtos.CreateTicketRequest;
import com.nexusai.ticket.TicketPriority;
import java.util.Arrays;
import java.util.Optional;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * Gives the model one tool. Calling it only records a suggestion: the tool has no access to the
 * database, and the ticket description is the user's own message, so the model cannot add details.
 */
@Component
public class OllamaTicketDrafter implements TicketDrafter {

    private static final String INSTRUCTIONS = """
            The user wants an IT support ticket. Call the proposeTicket tool exactly once.
            The title summarises the user's problem. Do not invent details.
            Use HIGH only if the user cannot work at all, LOW for minor requests, otherwise MEDIUM.
            """;

    private final ChatClient client;

    public OllamaTicketDrafter(ChatModel model) {
        this.client = ChatClient.create(model);
    }

    @Override
    public Optional<CreateTicketRequest> draft(String message) {
        Proposal proposal = new Proposal();
        client.prompt().system(INSTRUCTIONS).user(message).tools(proposal).call().content();
        return toRequest(proposal.title, proposal.priority, message);
    }

    /** Model output is untrusted: trim it, limit it and fall back to MEDIUM. */
    static Optional<CreateTicketRequest> toRequest(String title, String priority, String message) {
        if (title == null || title.isBlank()) {
            return Optional.empty();
        }
        String shortTitle = title.strip();
        if (shortTitle.length() > 200) {
            shortTitle = shortTitle.substring(0, 200);
        }
        TicketPriority level = Arrays.stream(TicketPriority.values())
                .filter(p -> p.name().equalsIgnoreCase(String.valueOf(priority).strip()))
                .findFirst()
                .orElse(TicketPriority.MEDIUM);
        return Optional.of(new CreateTicketRequest(shortTitle, message.strip(), level));
    }

    static class Proposal {
        private String title;
        private String priority;

        @Tool(description = "Draft an IT support ticket for the user to review. It does not create the ticket.",
                returnDirect = true)
        public String proposeTicket(@ToolParam(description = "The problem in under ten words") String title,
                                    @ToolParam(description = "LOW, MEDIUM or HIGH") String priority) {
            if (this.title == null) {   // only the first call of an interaction counts
                this.title = title;
                this.priority = priority;
            }
            return "drafted";
        }
    }
}
