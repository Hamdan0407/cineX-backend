package com.bookmyshow.ai.recommendation;

import com.bookmyshow.entity.Movie;
import com.bookmyshow.repository.MovieRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RecommendationServiceTest {

    @Mock
    private MovieRepository movieRepository;
    @Mock
    private UserInteractionRepository interactionRepository;
    @Mock
    private RecommendationFeedbackRepository feedbackRepository;

    private RecommendationService service;
    private Movie sciFiMovie;
    private Movie comedyMovie;

    @BeforeEach
    void setUp() {
        service = new RecommendationService(movieRepository, interactionRepository, feedbackRepository);

        sciFiMovie = new Movie();
        sciFiMovie.setId(1L);
        sciFiMovie.setTmdbId(157336L);
        sciFiMovie.setTitle("Interstellar");
        sciFiMovie.setGenre("Science Fiction, Drama");
        sciFiMovie.setCatalogActive(true);

        comedyMovie = new Movie();
        comedyMovie.setId(2L);
        comedyMovie.setTmdbId(999L);
        comedyMovie.setTitle("Comedy Night");
        comedyMovie.setGenre("Comedy");
        comedyMovie.setCatalogActive(true);
    }

    @Test
    void personalizedRecommendationsPrioritizeUserAffinity() {
        UserInteraction view = new UserInteraction();
        view.setTmdbId(157336L);
        view.setWeight(5);

        when(movieRepository.findAll()).thenReturn(List.of(comedyMovie, sciFiMovie));
        when(interactionRepository.findTop50ByUserIdOrderByCreatedAtDesc(10L)).thenReturn(List.of(view));

        List<RecommendationDto> results = service.getPersonalizedRecommendations(10L, "Chennai");

        assertFalse(results.isEmpty());
        assertEquals("Interstellar", results.get(0).getTitle());
        assertEquals("HYBRID", results.get(0).getStrategy());
    }

    @Test
    void similarMoviesUseGenreJaccardSimilarity() {
        Movie sciFi2 = new Movie();
        sciFi2.setId(3L);
        sciFi2.setTmdbId(27205L);
        sciFi2.setTitle("Inception");
        sciFi2.setGenre("Science Fiction, Thriller");
        sciFi2.setCatalogActive(true);

        when(movieRepository.findAll()).thenReturn(List.of(sciFiMovie, comedyMovie, sciFi2));

        List<RecommendationDto> similar = service.getSimilarMovies(1L);

        assertEquals(2, similar.size());
        assertEquals("Inception", similar.get(0).getTitle());
    }

    @Test
    void recordFeedbackPersistsFeedback() {
        when(feedbackRepository.save(any(RecommendationFeedback.class)))
                .thenAnswer(inv -> {
                    RecommendationFeedback fb = inv.getArgument(0);
                    fb.setId(7L);
                    return fb;
                });

        RecommendationFeedback saved = service.recordFeedback(10L, 157336L, "LIKE");
        assertEquals(7L, saved.getId());
    }
}
