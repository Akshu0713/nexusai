package com.nexusai.chat;

import java.util.Optional;

/** Asks the model to call the status tool. Returns the argument it passed, if it called it. */
public interface TicketStatusSelector {

    Optional<String> ticketId(String message);
}
