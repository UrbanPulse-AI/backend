package com.urbanpulse.service;

/** Feedback or a photo was sent at a point in the complaint's life where it isn't accepted (409). */
public class FeedbackNotAllowedException extends RuntimeException {

    public FeedbackNotAllowedException(String message) {
        super(message);
    }
}
