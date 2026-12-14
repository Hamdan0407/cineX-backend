package com.bookmyshow.search;

import com.bookmyshow.entity.SearchOutboxEvent;
import com.bookmyshow.messaging.RabbitMqConfig;
import com.bookmyshow.repository.SearchOutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "cinex.rabbitmq.enabled", havingValue = "true")
public class SearchOutboxPublisher {
    private final SearchOutboxEventRepository repository;
    private final RabbitTemplate rabbitTemplate;

    @Scheduled(fixedDelayString = "${cinex.search.outbox.poll-ms:1000}")
    @Transactional
    public void publishPending() {
        Instant now = Instant.now();
        for (SearchOutboxEvent event : repository.findByPublishedAtIsNullAndNextAttemptAtLessThanEqualOrderByIdAsc(now, PageRequest.of(0, 50))) {
            try {
                rabbitTemplate.convertAndSend(RabbitMqConfig.EVENTS_EXCHANGE, "search.movie", new MovieIndexEvent(event.getId(), event.getEventType(), event.getMovieId(), event.getPayload()));
                event.setPublishedAt(now);
                event.setLastError(null);
            } catch (Exception ex) {
                event.setAttempts(event.getAttempts() + 1);
                event.setLastError(ex.getMessage());
                event.setNextAttemptAt(now.plusSeconds(Math.min(300, 1L << Math.min(event.getAttempts(), 8))));
                log.warn("Search outbox event {} publish failed (attempt {}): {}", event.getId(), event.getAttempts(), ex.getMessage());
            }
            repository.save(event);
        }
    }
}
