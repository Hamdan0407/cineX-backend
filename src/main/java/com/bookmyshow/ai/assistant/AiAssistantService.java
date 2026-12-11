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
import com.bookmyshow.dto.BookingResponse;
import com.bookmyshow.service.BookingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

@Service
public class AiAssistantService {

    private final AiConversationRepository conversationRepository;
    private final AiMessageRepository messageRepository;
    private final AiFeedbackRepository feedbackRepository;
    private final KnowledgeBaseService knowledgeBaseService;
    private final BookingAssistantTools assistantTools;
    private final BookingService bookingService;

    public AiAssistantService(AiConversationRepository conversationRepository,
                              AiMessageRepository messageRepository,
                              AiFeedbackRepository feedbackRepository,
                              KnowledgeBaseService knowledgeBaseService,
                              BookingAssistantTools assistantTools) {
        this(conversationRepository, messageRepository, feedbackRepository, knowledgeBaseService,
                assistantTools, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AiAssistantService(AiConversationRepository conversationRepository,
                              AiMessageRepository messageRepository,
                              AiFeedbackRepository feedbackRepository,
                              KnowledgeBaseService knowledgeBaseService,
                              BookingAssistantTools assistantTools,
                              BookingService bookingService) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.feedbackRepository = feedbackRepository;
        this.knowledgeBaseService = knowledgeBaseService;
        this.assistantTools = assistantTools;
        this.bookingService = bookingService;
    }

    public ChatResponse chat(Long userId, String clerkUserId, UUID conversationId, String userMessage, String city) {
        AiConversation conversation = resolveConversation(userId, clerkUserId, conversationId, userMessage);

        AiMessage userMsg = new AiMessage();
        userMsg.setConversationId(conversation.getId());
        userMsg.setRole("USER");
        userMsg.setContent(userMessage);
        messageRepository.save(userMsg);

        String reply = generateGroundedReply(userMessage, city, clerkUserId);

        AiMessage assistantMsg = new AiMessage();
        assistantMsg.setConversationId(conversation.getId());
        assistantMsg.setRole("ASSISTANT");
        assistantMsg.setContent(reply);
        AiMessage savedReply = messageRepository.save(assistantMsg);

        conversation.setUpdatedAt(Instant.now());
        conversationRepository.save(conversation);

        return new ChatResponse(conversation.getId(), savedReply.getId(), reply);
    }

    public ChatResponse chat(Long userId, UUID conversationId, String userMessage, String city) {
        return chat(userId, null, conversationId, userMessage, city);
    }

    public List<AiConversation> listConversations(Long userId, String clerkUserId) {
        if (clerkUserId != null && !clerkUserId.isBlank()) {
            return conversationRepository.findByClerkUserIdOrderByUpdatedAtDesc(clerkUserId);
        }
        if (userId == null) {
            return List.of();
        }
        return conversationRepository.findByUserIdOrderByUpdatedAtDesc(userId);
    }

    public List<AiMessage> getConversationMessages(UUID conversationId, String clerkUserId) {
        requireConversationOwner(conversationId, clerkUserId);
        return messageRepository.findByConversationIdOrderByCreatedAtAsc(conversationId);
    }

    public void deleteConversation(UUID conversationId, String clerkUserId) {
        requireConversationOwner(conversationId, clerkUserId);
        conversationRepository.deleteById(conversationId);
    }

    public AiFeedback recordFeedback(UUID conversationId, Long messageId, int rating, String comment, String clerkUserId) {
        requireConversationOwner(conversationId, clerkUserId);
        AiFeedback feedback = new AiFeedback();
        feedback.setConversationId(conversationId);
        feedback.setMessageId(messageId);
        feedback.setRating(rating);
        feedback.setComment(comment);
        return feedbackRepository.save(feedback);
    }

    /** Retained for non-HTTP callers; HTTP feedback always supplies a Clerk identity. */
    public AiFeedback recordFeedback(UUID conversationId, Long messageId, int rating, String comment) {
        AiFeedback feedback = new AiFeedback();
        feedback.setConversationId(conversationId);
        feedback.setMessageId(messageId);
        feedback.setRating(rating);
        feedback.setComment(comment);
        return feedbackRepository.save(feedback);
    }

    private AiConversation resolveConversation(Long userId, String clerkUserId, UUID conversationId, String prompt) {
        if (conversationId != null) {
            return conversationRepository.findById(conversationId)
                    .filter(existing -> owns(existing, userId, clerkUserId))
                    .orElseGet(() -> createConversation(userId, prompt));
        }
        return createConversation(userId, clerkUserId, prompt);
    }

    private AiConversation createConversation(Long userId, String prompt) {
        return createConversation(userId, null, prompt);
    }

    private AiConversation createConversation(Long userId, String clerkUserId, String prompt) {
        AiConversation conv = new AiConversation();
        conv.setUserId(userId);
        conv.setClerkUserId(clerkUserId);
        conv.setTitle(prompt != null && prompt.length() > 60 ? prompt.substring(0, 60) + "..." : prompt);
        return conversationRepository.save(conv);
    }

    private void requireConversationOwner(UUID conversationId, String clerkUserId) {
        if (clerkUserId == null || clerkUserId.isBlank()) {
            throw new org.springframework.security.access.AccessDeniedException("Authenticated Clerk identity required");
        }
        AiConversation conversation = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new com.bookmyshow.exception.ResourceNotFoundException("Conversation not found"));
        if (!clerkUserId.equals(conversation.getClerkUserId())) {
            throw new org.springframework.security.access.AccessDeniedException("Access denied");
        }
    }

    private boolean owns(AiConversation conversation, Long userId, String clerkUserId) {
        if (clerkUserId != null && clerkUserId.equals(conversation.getClerkUserId())) return true;
        return clerkUserId == null && userId != null && userId.equals(conversation.getUserId());
    }

    private String generateGroundedReply(String query, String city, String clerkUserId) {
        String lower = query == null ? "" : query.toLowerCase();
        boolean asksToManageBooking = lower.contains("booking") || lower.contains("ticket")
                || lower.startsWith("confirm cancel");
        if ((lower.contains("cancel") || lower.contains("cancellation")) && asksToManageBooking) {
            return handleCancellationRequest(query, lower, clerkUserId);
        }

        String policyContext = knowledgeBaseService.retrieveRelevantContext(query);
        if (!policyContext.isEmpty()) {
            return policyContext;
        }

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
            if (lower.contains("seat") || lower.contains("available")) {
                String resolvedCity = (city != null && !city.isBlank()) ? city : "Chennai";
                List<ShowResponse> shows = top.getTmdbId() != null
                        ? assistantTools.getShowtimes(top.getTmdbId(), resolvedCity)
                        : List.of();
                if (shows.isEmpty()) {
                    return String.format("I couldn’t find a live show for %s in %s.", top.getTitle(), resolvedCity);
                }
                ShowResponse show = shows.get(0);
                long available = assistantTools.getSeatAvailability(show.getId()).stream()
                        .filter(seat -> "AVAILABLE".equalsIgnoreCase(seat.getStatus())).count();
                return String.format("%s has %d available seats for the %s show in %s.",
                        top.getTitle(), available, show.getShowTime(), resolvedCity);
            }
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

    private String handleCancellationRequest(String query, String lower, String clerkUserId) {
        if (clerkUserId == null || clerkUserId.isBlank() || bookingService == null) {
            return "Please sign in first so I can securely find and cancel your booking.";
        }

        java.util.regex.Matcher confirmation = java.util.regex.Pattern
                .compile("(?:confirm\\s+)?cancel(?:\\s+(?:booking|ticket))?\\s+(?:#|id\\s*)?(\\d+)")
                .matcher(lower.trim());
        if (confirmation.matches() && lower.startsWith("confirm")) {
            Long bookingId = Long.valueOf(confirmation.group(1));
            BookingResponse booking;
            try {
                booking = bookingService.getBooking(bookingId);
            } catch (RuntimeException ex) {
                return "I couldn’t find that booking. Please check the booking ID and try again.";
            }
            if (!clerkUserId.equals(booking.getClerkUserId())) {
                return "I can only cancel bookings belonging to your CineX account.";
            }
            try {
                bookingService.cancelBooking(bookingId);
                return String.format("Booking #%d has been cancelled. The eligible refund will follow CineX’s refund policy.", bookingId);
            } catch (RuntimeException ex) {
                return "I couldn’t cancel that booking because it is no longer eligible for cancellation.";
            }
        }

        List<BookingResponse> bookings = bookingService.getBookingsByClerkUserId(clerkUserId).stream()
                .filter(booking -> !"CANCELLED".equalsIgnoreCase(booking.getBookingStatus())
                        && !"CANCELLED".equalsIgnoreCase(booking.getStatus()))
                .limit(5)
                .toList();
        if (bookings.isEmpty()) {
            return "I couldn’t find an active booking on your CineX account.";
        }
        String options = bookings.stream()
                .map(booking -> String.format("#%d — %s at %s (%s)", booking.getBookingId(),
                        booking.getMovieTitle() != null ? booking.getMovieTitle() : "Movie",
                        booking.getShowTime() != null ? booking.getShowTime() : "scheduled time",
                        booking.getBookingStatus() != null ? booking.getBookingStatus() : "BOOKED"))
                .collect(java.util.stream.Collectors.joining("\n"));
        return "I found these active bookings:\n" + options
                + "\n\nReply `confirm cancel <booking-id>` to cancel one. Tickets can be cancelled up to 2 hours before showtime for a 75% refund.";
    }

    public record ChatResponse(UUID conversationId, Long messageId, String reply) {
    }
}
