package com.bookmyshow.search;

import com.bookmyshow.entity.Movie;
import com.bookmyshow.repository.MovieRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "cinex.rabbitmq.enabled", havingValue = "true")
public class SearchIndexConsumer {
    private final MovieRepository movieRepository;
    private final MovieSearchService searchService;

    @RabbitListener(queues = "${cinex.search.queue:cinex.search.indexing}", containerFactory = "searchRabbitListenerContainerFactory")
    public void consume(MovieIndexEvent event) {
        if (event == null || event.movieId() == null) return;
        if ("MOVIE_DELETE".equals(event.eventType())) {
            searchService.deleteIndex(event.movieId());
            return;
        }
        Movie movie = movieRepository.findById(event.movieId()).orElse(null);
        if (movie != null) searchService.index(movie);
    }
}
