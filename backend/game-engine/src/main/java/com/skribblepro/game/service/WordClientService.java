package com.skribblepro.game.service;

import com.skribblepro.dto.word.WordListResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
public class WordClientService {

    private static final Logger log = LoggerFactory.getLogger(WordClientService.class);

    private static final List<String> EMERGENCY_FALLBACK_WORDS = List.of(
            "pizza", "dragon", "robot", "castle", "telescope",
            "rocket", "guitar", "volcano", "penguin", "compass",
            "lighthouse", "umbrella", "rainbow", "pyramid", "anchor"
    );

    private final RestClient restClient;

    public WordClientService(@Value("${word-service.url:http://localhost:8083}") String wordServiceUrl) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(6));

        this.restClient = RestClient.builder()
                .baseUrl(wordServiceUrl)
                .requestFactory(requestFactory)
                .build();
    }

    public List<String> fetchWords(String category, int count) {
        String safeCategory = (category == null || category.isBlank()) ? "General" : category.trim();
        int safeCount = Math.max(1, count);

        try {
            WordListResponse response = restClient.get()
                    .uri("/words?category={category}&count={count}", safeCategory, safeCount)
                    .retrieve()
                    .body(WordListResponse.class);

            if (response != null && response.words() != null && !response.words().isEmpty()) {
                return response.words();
            }
        } catch (Exception ex) {
            log.warn("Word Service unavailable for category '{}', using local fallback pool: {}", safeCategory, ex.getMessage());
        }

        List<String> fallback = new ArrayList<>(EMERGENCY_FALLBACK_WORDS);
        Collections.shuffle(fallback);
        return new ArrayList<>(fallback.subList(0, Math.min(safeCount, fallback.size())));
    }
}
