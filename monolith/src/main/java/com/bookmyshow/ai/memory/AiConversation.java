package com.bookmyshow.ai.memory;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;

import java.time.Instant;
import java.util.UUID;

@Data
@Entity
@Table(name = "ai_conversations")
public class AiConversation {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "clerk_user_id", length = 128)
    private String clerkUserId;

    @Column(length = 200)
    private String title;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
