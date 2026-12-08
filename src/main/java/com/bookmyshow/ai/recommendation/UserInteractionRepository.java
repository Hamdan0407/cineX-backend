package com.bookmyshow.ai.recommendation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface UserInteractionRepository extends JpaRepository<UserInteraction, Long> {
    List<UserInteraction> findTop50ByUserIdOrderByCreatedAtDesc(Long userId);
}
