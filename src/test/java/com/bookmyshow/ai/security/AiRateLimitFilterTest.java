package com.bookmyshow.ai.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiRateLimitFilterTest {

    @Mock
    private ObjectProvider<StringRedisTemplate> redisTemplateProvider;

    @Test
    void allowRequestEnforcesPerMinuteLimit() {
        when(redisTemplateProvider.getIfAvailable()).thenReturn(null);
        AiRateLimitFilter filter = new AiRateLimitFilter(redisTemplateProvider);

        for (int i = 0; i < 30; i++) {
            assertTrue(filter.allowRequest("ip:127.0.0.1"));
        }
        assertFalse(filter.allowRequest("ip:127.0.0.1"));
    }
}
