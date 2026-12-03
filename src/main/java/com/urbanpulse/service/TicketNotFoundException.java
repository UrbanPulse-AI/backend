package com.urbanpulse.service;

/** No complaint has this ticket id (404). Deliberately vague: it doesn't say whether the format was valid. */
public class TicketNotFoundException extends RuntimeException {

    public TicketNotFoundException() {
        super("No complaint found for this ticket id. Check it and try again.");
    }
}
