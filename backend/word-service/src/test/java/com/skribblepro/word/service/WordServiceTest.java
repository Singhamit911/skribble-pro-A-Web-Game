package com.skribblepro.word.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WordServiceTest {

    @Mock
    private GeminiClient geminiClient;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ListOperations<String, String> listOperations;

    private WordService wordService;

    @BeforeEach
    void setUp() {
        wordService = new WordService();
    }

    @Test
    @DisplayName("getWords returns requested count of unique words for known category")
    void testGetWordsForCategory() {
        List<String> words = wordService.getWords("Animals", 3);

        assertThat(words).hasSize(3);
        assertThat(new HashSet<>(words)).hasSize(3);
    }

    @Test
    @DisplayName("getWords falls back to General category when unknown category is requested")
    void testFallbackToGeneral() {
        List<String> words = wordService.getWords("UnknownCategory", 3);

        assertThat(words).hasSize(3);
        assertThat(wordService.normalizeCategory("UnknownCategory")).isEqualTo("General");
    }

    @Test
    @DisplayName("getWords bounds count safely to at least 1 and at most pool size")
    void testBoundsCountSafely() {
        assertThat(wordService.getWords("Food", 0)).hasSize(1);
        assertThat(wordService.getWords("Food", 100)).hasSize(25);
    }

    @Test
    @DisplayName("exposes all 6 curated categories including Tech and Movies")
    void testAvailableCategories() {
        assertThat(wordService.getAvailableCategories())
                .containsExactly("General", "Animals", "Food", "Gaming", "Tech", "Movies");
        assertThat(wordService.normalizeCategory("tech")).isEqualTo("Tech");
        assertThat(wordService.normalizeCategory("MOVIES")).isEqualTo("Movies");
        assertThat(wordService.getWords("Movies", 3)).hasSize(3);
        assertThat(wordService.getWords("Tech", 3)).hasSize(3);
    }

    @Test
    @DisplayName("getWords serves from Redis cache without calling Gemini when cache has enough words")
    void testCacheHitSkipsGemini() {
        WordService cachedService = new WordService(geminiClient, redisTemplate, 60, 30);
        when(redisTemplate.opsForList()).thenReturn(listOperations);
        when(listOperations.size("words:category:animals")).thenReturn(10L);
        when(listOperations.leftPop("words:category:animals", 3L)).thenReturn(List.of("otter", "panda", "zebra"));

        List<String> words = cachedService.getWords("Animals", 3);

        assertThat(words).containsExactly("otter", "panda", "zebra");
        verifyNoInteractions(geminiClient);
    }

    @Test
    @DisplayName("getWords calls Gemini on cache miss, returns requested words, and caches remaining words for 1h")
    void testCacheMissRefillsFromGemini() {
        WordService cachedService = new WordService(geminiClient, redisTemplate, 60, 30);
        when(redisTemplate.opsForList()).thenReturn(listOperations);
        when(listOperations.size("words:category:movies")).thenReturn(0L);
        when(geminiClient.isConfigured()).thenReturn(true);
        when(geminiClient.generateWords("Movies", 30)).thenReturn(
                List.of("popcorn", "camera", "oscar", "ticket", "curtain", "villain")
        );

        List<String> words = cachedService.getWords("Movies", 3);

        assertThat(words).hasSize(3);
        assertThat(new HashSet<>(words)).hasSize(3);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> cachedCaptor = ArgumentCaptor.forClass(List.class);
        verify(listOperations).rightPushAll(eq("words:category:movies"), cachedCaptor.capture());
        assertThat(cachedCaptor.getValue()).hasSize(3);
        assertThat(cachedCaptor.getValue()).doesNotContainAnyElementsOf(words);
        verify(redisTemplate).expire("words:category:movies", Duration.ofMinutes(60));
    }

    @Test
    @DisplayName("getWords falls back gracefully without poisoning Redis cache when Gemini fails or Redis errors")
    void testGeminiFailureAndRedisErrorFallback() {
        WordService cachedService = new WordService(geminiClient, redisTemplate, 60, 30);
        when(redisTemplate.opsForList()).thenThrow(new RuntimeException("Redis down"));
        when(geminiClient.isConfigured()).thenReturn(true);
        when(geminiClient.generateWords("Tech", 30)).thenReturn(List.of());

        List<String> words = cachedService.getWords("Tech", 3);

        assertThat(words).hasSize(3);
        assertThat(new HashSet<>(words)).hasSize(3);
        verify(redisTemplate, never()).expire(eq("words:category:tech"), eq(Duration.ofMinutes(60)));
        verify(listOperations, never()).rightPushAll(eq("words:category:tech"), anyList());
    }
}
