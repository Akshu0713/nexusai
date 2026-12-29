package com.nexusai.chat;

import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fixed wording decides when the status tool is offered, and which ticket the user named. */
final class TicketStatusRequest {

    private static final Pattern TICKET_NUMBER =
            Pattern.compile("(?i)\\bticket(?:\\s+(?:number|no\\.?|id))?\\s*#?\\s*(\\d{1,12})\\b");
    private static final Pattern ASKS_FOR_STATUS =
            Pattern.compile("(?i)\\b(?:status|update|progress|check|open|closed|resolved|happening|where)\\b");

    private TicketStatusRequest() {
    }

    static OptionalLong ticketNumber(String message) {
        Matcher number = TICKET_NUMBER.matcher(message);
        return ASKS_FOR_STATUS.matcher(message).find() && number.find()
                ? OptionalLong.of(Long.parseLong(number.group(1)))
                : OptionalLong.empty();
    }

    /** The model's argument is untrusted: it must be the number the user typed. */
    static boolean matches(String argument, long typed) {
        return argument != null && argument.strip().replaceFirst("^#", "").equals(Long.toString(typed));
    }
}
