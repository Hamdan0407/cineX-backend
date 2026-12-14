package com.bookmyshow.ai.assistant;

import com.bookmyshow.ai.memory.AiConversation;
import com.bookmyshow.ai.memory.AiFeedback;
import com.bookmyshow.ai.memory.AiMessage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiAssistantController {

    private final AiAssistantService assistantService;

    @PostMapping("/chat")
    public ResponseEntity<AiAssistantService.ChatResponse> chat(
            @Valid @RequestBody ChatRequest request,
            Authentication authentication) {
        Long userId = extractUserId(authentication);
        String clerkUserId = extractClerkUserId(authentication);
        return ResponseEntity.ok(assistantService.chat(
                userId, clerkUserId, request.getConversationId(), request.getMessage(), request.getCity()));
    }

    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamChat(
            @Valid @RequestBody ChatRequest request,
            Authentication authentication) {
        Long userId = extractUserId(authentication);
        String clerkUserId = extractClerkUserId(authentication);
        SseEmitter emitter = new SseEmitter(30_000L);
        AiAssistantService.ChatResponse response = assistantService.chat(
                userId, clerkUserId, request.getConversationId(), request.getMessage(), request.getCity());
        try {
            emitter.send(SseEmitter.event()
                    .name("message")
                    .data(response));
            emitter.complete();
        } catch (IOException ex) {
            emitter.completeWithError(ex);
        }
        return emitter;
    }

    @GetMapping("/conversations")
    public ResponseEntity<List<AiConversation>> listConversations(Authentication authentication) {
        return ResponseEntity.ok(assistantService.listConversations(extractUserId(authentication), extractClerkUserId(authentication)));
    }

    @GetMapping("/conversations/{id}")
    public ResponseEntity<List<AiMessage>> getConversation(@PathVariable UUID id, Authentication authentication) {
        return ResponseEntity.ok(assistantService.getConversationMessages(id, extractClerkUserId(authentication)));
    }

    @DeleteMapping("/conversations/{id}")
    public ResponseEntity<Void> deleteConversation(@PathVariable UUID id, Authentication authentication) {
        assistantService.deleteConversation(id, extractClerkUserId(authentication));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/feedback")
    public ResponseEntity<Map<String, Object>> submitFeedback(@Valid @RequestBody FeedbackRequest request, Authentication authentication) {
        AiFeedback saved = assistantService.recordFeedback(
                request.getConversationId(),
                request.getMessageId(),
                request.getRating(),
                request.getComment(), extractClerkUserId(authentication));
        return ResponseEntity.ok(Map.of("id", saved.getId(), "status", "RECORDED"));
    }

    private Long extractUserId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        try {
            return Long.parseLong(authentication.getName());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String extractClerkUserId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal())) {
            return null;
        }
        return authentication.getName();
    }

    @Data
    public static class ChatRequest {
        private UUID conversationId;
        @NotBlank
        @Size(max = 2000, message = "Message must be 2000 characters or fewer")
        private String message;
        @Size(max = 80, message = "City must be 80 characters or fewer")
        private String city;
    }

    @Data
    public static class FeedbackRequest {
        @NotNull
        private UUID conversationId;
        private Long messageId;
        @Min(1)
        @Max(5)
        private int rating;
        @Size(max = 1000, message = "Comment must be 1000 characters or fewer")
        private String comment;
    }
}
