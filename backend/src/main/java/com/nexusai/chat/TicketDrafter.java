package com.nexusai.chat;

import com.nexusai.ticket.TicketDtos.CreateTicketRequest;
import java.util.Optional;

/** Empty when the model did not call the tool. Tests replace this, so they need no Ollama. */
public interface TicketDrafter {

    Optional<CreateTicketRequest> draft(String message);
}
