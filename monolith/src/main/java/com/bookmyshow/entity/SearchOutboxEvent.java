package com.bookmyshow.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.Instant;

@Entity
@Table(name = "search_outbox_events", indexes = @Index(name = "idx_search_outbox_pending", columnList = "publishedAt,nextAttemptAt"))
@Data
public class SearchOutboxEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private String eventType;
    @Column(nullable = false) private Long movieId;
    @Column(nullable = false, length = 20000) private String payload;
    @Column(nullable = false) private Instant createdAt = Instant.now();
    private Instant publishedAt;
    @Column(nullable = false) private int attempts = 0;
    private Instant nextAttemptAt;
    @Column(length = 1000) private String lastError;
}
