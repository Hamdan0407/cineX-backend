package com.bookmyshow.monitoring;

import com.bookmyshow.repository.BookingRepository;
import com.bookmyshow.repository.MovieRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.health.Status;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CineXHealthIndicatorFailureTest {
    @Test
    void reportsDatabaseAndRedisOutagesWithoutLeakingConnectionDetailsThenRecovers() {
        MovieRepository movies = mock(MovieRepository.class);
        BookingRepository bookings = mock(BookingRepository.class);
        ObjectProvider<RedisConnectionFactory> provider = mock(ObjectProvider.class);
        RedisConnectionFactory redisFactory = mock(RedisConnectionFactory.class);
        RedisConnection redisConnection = mock(RedisConnection.class);
        when(provider.getIfAvailable()).thenReturn(redisFactory);
        when(movies.count()).thenThrow(new IllegalStateException(
                "jdbc:postgresql://user:credential@db.internal/app?password=secret"))
                .thenReturn(1L);
        when(bookings.count()).thenReturn(0L);
        when(redisFactory.getConnection()).thenThrow(new IllegalStateException("redis password=secret"))
                .thenReturn(redisConnection);
        when(redisConnection.ping()).thenReturn("PONG");

        CineXHealthIndicator indicator = new CineXHealthIndicator(movies, bookings, provider);

        var failed = indicator.health();
        assertEquals(Status.DOWN, failed.getStatus());
        assertEquals("DOWN", failed.getDetails().get("database"));
        assertEquals("DOWN", failed.getDetails().get("redisCache"));
        assertFalse(failed.toString().contains("credential"));
        assertFalse(failed.toString().contains("secret"));

        var recovered = indicator.health();
        assertEquals(Status.UP, recovered.getStatus());
        assertEquals("UP", recovered.getDetails().get("database"));
        assertEquals("UP", recovered.getDetails().get("redisCache"));
    }
}
