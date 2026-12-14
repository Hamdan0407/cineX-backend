package com.bookmyshow.search;

public record MovieIndexEvent(Long eventId, String eventType, Long movieId, String payload) {}
