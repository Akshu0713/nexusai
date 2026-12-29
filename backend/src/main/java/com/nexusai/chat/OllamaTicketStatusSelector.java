package com.nexusai.chat;

import java.util.Optional;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * Gives the model one tool. The tool only records which ticket was asked for: it cannot read
 * anything. ChatService looks the ticket up as the signed-in user.
 */
@Component
public class OllamaTicketStatusSelector implements TicketStatusSelector {

    private static final String INSTRUCTIONS = """
            The user asks about an IT support ticket. Call the getTicketStatus tool exactly once
            with the ticket number from the message.
            """;

    private final ChatClient client;

    public OllamaTicketStatusSelector(ChatModel model) {
        this.client = ChatClient.create(model);
    }

    @Override
    public Optional<String> ticketId(String message) {
        Lookup lookup = new Lookup();
        client.prompt().system(INSTRUCTIONS).user(message).tools(lookup).call().content();
        return Optional.ofNullable(lookup.ticketId);
    }

    static class Lookup {
        private String ticketId;

        // returnDirect ends the exchange after the call, so the model cannot loop or reword the result.
        @Tool(description = "Look up the status of one support ticket.", returnDirect = true)
        public String getTicketStatus(@ToolParam(description = "The ticket number, digits only") String ticketId) {
            if (this.ticketId == null) {   // only the first call of an interaction counts
                this.ticketId = ticketId;
            }
            return "requested";
        }
    }
}
