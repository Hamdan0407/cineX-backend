package com.bookmyshow.ai.recommendation;

public enum InteractionEventType {
    MOVIE_VIEWED(1),
    MOVIE_SEARCHED(2),
    WISHLIST_ADDED(3),
    TICKET_BOOKED(5),
    POSITIVE_RATING(5);

    private final int defaultWeight;

    InteractionEventType(int defaultWeight) {
        this.defaultWeight = defaultWeight;
    }

    public int getDefaultWeight() {
        return defaultWeight;
    }
}
