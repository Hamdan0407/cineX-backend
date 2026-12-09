package com.bookmyshow.ai.assistant;

import com.bookmyshow.ai.memory.AiConversation;
import com.bookmyshow.ai.memory.AiConversationRepository;
import com.bookmyshow.ai.memory.AiFeedback;
import com.bookmyshow.ai.memory.AiFeedbackRepository;
import com.bookmyshow.ai.memory.AiMessage;
import com.bookmyshow.ai.memory.AiMessageRepository;
import com.bookmyshow.ai.rag.KnowledgeBaseService;
import com.bookmyshow.ai.tools.BookingAssistantTools;
import com.bookmyshow.dto.ShowResponse;
import com.bookmyshow.dto.BookableMovieResponse;
import com.bookmyshow.entity.Movie;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AiAssistantService {

    private final AiConversationRepository conversationRepository;
    private final AiMessageRepository messageRepository;
    private final AiFeedbackRepository feedbackRepository;
    private final KnowledgeBaseService knowledgeBaseService;
    private final BookingAssistantTools assistantTools;

    public ChatResponse chat(Long userId, UUID conversationId, String userMessage, String city) {
        AiConversation conversation = resolveConversation(userId, conversationId, userMessage);

        AiMessage userMsg = new AiMessage();
        userMsg.setConversationId(conversation.getId());
        userMsg.setRole("USER");
        userMsg.setContent(userMessage);
        messageRepository.save(userMsg);

        String reply = generateGroundedReply(userMessage, city);

        AiMessage assistantMsg = new AiMessage();
        assistantMsg.setConversationId(conversation.getId());
        assistantMsg.setRole("ASSISTANT");
        assistantMsg.setContent(reply);
        AiMessage savedReply = messageRepository.save(assistantMsg);

        conversation.setUpdatedAt(Instant.now());
        conversationRepository.save(conversation);

        return new ChatResponse(conversation.getId(), savedReply.getId(), reply);
    }

    public List<AiConversation> listConversations(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return conversationRepository.findByUserIdOrderByUpdatedAtDesc(userId);
    }

    public List<AiMessage> getConversationMessages(UUID conversationId) {
        return messageRepository.findByConversationIdOrderByCreatedAtAsc(conversationId);
    }

    public void deleteConversation(UUID conversationId) {
        conversationRepository.deleteById(conversationId);
    }

    public AiFeedback recordFeedback(UUID conversationId, Long messageId, int rating, String comment) {
        AiFeedback feedback = new AiFeedback();
        feedback.setConversationId(conversationId);
        feedback.setMessageId(messageId);
        feedback.setRating(rating);
        feedback.setComment(comment);
        return feedbackRepository.save(feedback);
    }

    private AiConversation resolveConversation(Long userId, UUID conversationId, String prompt) {
        if (conversationId != null) {
            return conversationRepository.findById(conversationId)
                    .orElseGet(() -> createConversation(userId, prompt));
        }
        return createConversation(userId, prompt);
    }

    private AiConversation createConversation(Long userId, String prompt) {
        AiConversation conv = new AiConversation();
        conv.setUserId(userId);
        conv.setTitle(prompt != null && prompt.length() > 60 ? prompt.substring(0, 60) + "..." : prompt);
        return conversationRepository.save(conv);
    }

    private String generateGroundedReply(String query, String city) {
        String policyContext = knowledgeBaseService.retrieveRelevantContext(query);
        if (!policyContext.isEmpty()) {
            return policyContext;
        }

        String lower = query == null ? "" : query.toLowerCase();
        if (lower.contains("recommend") || lower.contains("watch") || lower.contains("tonight")
                || lower.contains("playing") || lower.contains("showing")) {
            if (city == null || city.isBlank()) {
                return "Choose a city first and I’ll recommend movies with live CineX shows near you.";
            }
            List<BookableMovieResponse> movies = assistantTools.getMoviesShowingInCity(city);
            if (movies.isEmpty()) {
                return String.format("I couldn’t find any live CineX shows in %s today. Try another city or check again later.", city);
            }
            String recommendations = movies.stream()
                    .map(BookableMovieResponse::getTitle)
                    .filter(title -> title != null && !title.isBlank())
                    .limit(3)
                    .collect(java.util.stream.Collectors.joining(", "));
            return String.format("In %s tonight, you can watch %s. Tell me a title if you want showtimes and seat availability.", city, recommendations);
        }

        List<Movie> matches = assistantTools.searchMovies(query);
        if (!matches.isEmpty()) {
            Movie top = matches.get(0);
            boolean asksForDate = lower.contains("when") || lower.contains("date")
                    || lower.contains("release") || lower.contains("coming out")
                    || lower.contains("premiere");
            if (asksForDate) {
                if (top.getReleaseDate() != null) {
                    return String.format("%s is scheduled to release on %s.", top.getTitle(),
                            top.getReleaseDate().format(DateTimeFormatter.ofPattern("MMMM d, yyyy")));
                }
                return String.format("I found %s, but its release date is not available in the CineX catalogue yet.", top.getTitle());
            }
            String resolvedCity = (city != null && !city.isBlank()) ? city : "Chennai";
            List<ShowResponse> shows = top.getTmdbId() != null
                    ? assistantTools.getShowtimes(top.getTmdbId(), resolvedCity)
                    : List.of();
            if (!shows.isEmpty()) {
                ShowResponse first = shows.get(0);
                return String.format("%s (%s) has live shows in %s, including %s at ₹%.0f.",
                        top.getTitle(),
                        top.getGenre() != null ? top.getGenre() : "Cinema",
                        resolvedCity,
                        first.getShowTime(),
                        first.getPrice());
            }
            return String.format("I found %s (%s) on CineX. Select a city to view live showtimes and seats.",
                    top.getTitle(), top.getGenre() != null ? top.getGenre() : "Cinema");
        }

        return "I can help you find movies, check live showtimes and seat availability, or answer CineX cancellation and refund questions.";
    }

    public record ChatResponse(UUID conversationId, Long messageId, String reply) {
    }
}
