package com.bookmyshow.ai.recommendation;

import com.bookmyshow.messaging.RabbitMqConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.Map;

@Slf4j
@Service
public class InteractionService {

    private final UserInteractionRepository interactionRepository;
    private final RabbitTemplate rabbitTemplate;

    public InteractionService(UserInteractionRepository interactionRepository,
                              ObjectProvider<RabbitTemplate> rabbitTemplateProvider) {
        this.interactionRepository = interactionRepository;
        this.rabbitTemplate = rabbitTemplateProvider.getIfAvailable();
    }

    public UserInteraction recordInteraction(Long userId, Long movieId, Long tmdbId,
                                             InteractionEventType eventType, String city) {
        UserInteraction interaction = new UserInteraction();
        interaction.setUserId(userId);
        interaction.setMovieId(movieId);
        interaction.setTmdbId(tmdbId);
        interaction.setEventType(eventType);
        interaction.setWeight(eventType.getDefaultWeight());
        interaction.setCity(city);

        UserInteraction saved = interactionRepository.save(interaction);

        if (rabbitTemplate != null) {
            try {
                rabbitTemplate.convertAndSend(
                        RabbitMqConfig.EVENTS_EXCHANGE,
                        "user.interaction",
                        Map.of(
                                "interactionId", saved.getId(),
                                "userId", userId != null ? userId : 0L,
                                "tmdbId", tmdbId != null ? tmdbId : 0L,
                                "eventType", eventType.name(),
                                "weight", saved.getWeight()
                        )
                );
            } catch (Exception ex) {
                log.warn("Failed to publish user.interaction event: {}", ex.getMessage());
            }
        }
        return saved;
    }
}
