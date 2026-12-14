package com.bookmyshow.ai.recommendation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InteractionServiceTest {

    @Mock
    private UserInteractionRepository interactionRepository;

    @Mock
    private ObjectProvider<RabbitTemplate> rabbitTemplateProvider;

    @Test
    void recordInteractionAssignsDefaultWeightAndSaves() {
        when(rabbitTemplateProvider.getIfAvailable()).thenReturn(null);
        when(interactionRepository.save(any(UserInteraction.class)))
                .thenAnswer(invocation -> {
                    UserInteraction item = invocation.getArgument(0);
                    item.setId(42L);
                    return item;
                });

        InteractionService service = new InteractionService(interactionRepository, rabbitTemplateProvider);
        UserInteraction saved = service.recordInteraction(10L, null, 157336L, InteractionEventType.TICKET_BOOKED, "Chennai");

        assertEquals(42L, saved.getId());
        assertEquals(5, saved.getWeight());
        assertEquals(InteractionEventType.TICKET_BOOKED, saved.getEventType());
    }
}
