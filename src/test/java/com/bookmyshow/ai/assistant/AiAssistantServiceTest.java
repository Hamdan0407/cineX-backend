package com.bookmyshow.ai.assistant;

import com.bookmyshow.ai.memory.AiConversation;
import com.bookmyshow.ai.memory.AiConversationRepository;
import com.bookmyshow.ai.memory.AiFeedback;
import com.bookmyshow.ai.memory.AiFeedbackRepository;
import com.bookmyshow.ai.memory.AiMessage;
import com.bookmyshow.ai.memory.AiMessageRepository;
import com.bookmyshow.ai.rag.KnowledgeBaseService;
import com.bookmyshow.ai.tools.BookingAssistantTools;
import com.bookmyshow.entity.Movie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiAssistantServiceTest {

    @Mock
    private AiConversationRepository conversationRepository;
    @Mock
    private AiMessageRepository messageRepository;
    @Mock
    private AiFeedbackRepository feedbackRepository;
    @Mock
    private BookingAssistantTools assistantTools;

    private AiAssistantService service;

    @BeforeEach
    void setUp() {
        service = new AiAssistantService(
                conversationRepository,
                messageRepository,
                feedbackRepository,
                new KnowledgeBaseService(),
                assistantTools
        );
    }

    @Test
    void chatAnswersCancellationPolicyFromKnowledgeBase() {
        when(conversationRepository.save(any(AiConversation.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.save(any(AiMessage.class)))
                .thenAnswer(inv -> {
                    AiMessage msg = inv.getArgument(0);
                    msg.setId(1L);
                    return msg;
                });

        AiAssistantService.ChatResponse res = service.chat(10L, null, "What is your cancellation policy?", "Chennai");
        assertTrue(res.reply().contains("75% refund"));
    }

    @Test
    void chatSearchesMoviesWhenNoPolicyMatches() {
        Movie movie = new Movie();
        movie.setTitle("Interstellar");
        movie.setGenre("Science Fiction");

        when(conversationRepository.save(any(AiConversation.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.save(any(AiMessage.class)))
                .thenAnswer(inv -> {
                    AiMessage msg = inv.getArgument(0);
                    msg.setId(2L);
                    return msg;
                });
        when(assistantTools.searchMovies("Interstellar")).thenReturn(List.of(movie));

        AiAssistantService.ChatResponse res = service.chat(10L, null, "Interstellar", "Chennai");
        assertTrue(res.reply().contains("Interstellar"));
    }

    @Test
    void chatAnswersMovieReleaseDateQuestions() {
        Movie movie = new Movie();
        movie.setTitle("Avengers: Doomsday");
        movie.setReleaseDate(LocalDate.of(2026, 12, 17));

        when(conversationRepository.save(any(AiConversation.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.save(any(AiMessage.class)))
                .thenAnswer(inv -> {
                    AiMessage msg = inv.getArgument(0);
                    msg.setId(3L);
                    return msg;
                });
        when(assistantTools.searchMovies("when is doomsday")).thenReturn(List.of(movie));

        AiAssistantService.ChatResponse res = service.chat(10L, null, "when is doomsday", "Bengaluru");
        assertTrue(res.reply().contains("December 17, 2026"));
    }

    @Test
    void recordFeedbackSavesRating() {
        when(feedbackRepository.save(any(AiFeedback.class)))
                .thenAnswer(inv -> {
                    AiFeedback fb = inv.getArgument(0);
                    fb.setId(9L);
                    return fb;
                });

        AiFeedback saved = service.recordFeedback(UUID.randomUUID(), 2L, 5, "Helpful");
        assertEquals(9L, saved.getId());
    }
}
