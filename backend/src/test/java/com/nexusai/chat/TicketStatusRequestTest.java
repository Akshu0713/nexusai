package com.nexusai.chat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TicketStatusRequestTest {

    @Test
    void findsTheNumberOnlyWhenTheStatusIsAskedFor() {
        assertThat(TicketStatusRequest.ticketNumber("What is the status of ticket #12?")).hasValue(12);
        assertThat(TicketStatusRequest.ticketNumber("Is ticket number 3 resolved?")).hasValue(3);
        assertThat(TicketStatusRequest.ticketNumber("Ticket 4 says my laptop is slow")).isEmpty();
        assertThat(TicketStatusRequest.ticketNumber("How do I check the status of a ticket?")).isEmpty();
    }

    @Test
    void theModelsArgumentMustBeTheTypedNumber() {
        assertThat(TicketStatusRequest.matches(" #7 ", 7)).isTrue();
        assertThat(TicketStatusRequest.matches("8", 7)).isFalse();
        assertThat(TicketStatusRequest.matches("7 or 8", 7)).isFalse();
        assertThat(TicketStatusRequest.matches(null, 7)).isFalse();
    }
}
