package com.bookmyshow.repository;

import com.bookmyshow.entity.SearchOutboxEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.List;

public interface SearchOutboxEventRepository extends JpaRepository<SearchOutboxEvent, Long> {
    List<SearchOutboxEvent> findByPublishedAtIsNullAndNextAttemptAtLessThanEqualOrderByIdAsc(Instant now, Pageable pageable);
}
