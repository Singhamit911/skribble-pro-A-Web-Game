package com.skribblepro.word.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Component
public class GeminiClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiClient.class);
    private static final Pattern DRAWABLE_WORD_PATTERN = Pattern.compile("^[a-z]{3,14}$");
    private static final int MAX_PARSE_ATTEMPTS = 2;

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String model;

    @Autowired
    public GeminiClient(@Value("${gemini.api.key:}") String apiKey,
                        @Value("${gemini.api.model:gemini-flash-lite-latest}") String model,
                        @Value("${gemini.api.base-url:https://generativelanguage.googleapis.com}") String baseUrl,
                        @Value("${gemini.api.timeout-ms:5000}") int timeoutMs,
                        ObjectMapper objectMapper) {
        this(buildRestClient(baseUrl, timeoutMs), objectMapper, apiKey, model);
    }

    GeminiClient(RestClient restClient, ObjectMapper objectMapper, String apiKey, String model) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.model = (model != null && !model.isBlank()) ? model.trim() : "gemini-flash-lite-latest";
    }

    public boolean isConfigured() {
        return !apiKey.isBlank() && !"your_gemini_api_key_here".equalsIgnoreCase(apiKey);
    }

    /**
     * Requests a fresh batch of drawable nouns from Google Gemini REST API.
     * Retries once on JSON parse failure; returns an empty list when unconfigured or unreachable.
     */
    public List<String> generateWords(String category, int count) {
        if (!isConfigured()) {
            log.debug("Gemini API key not configured; skipping AI generation for category '{}'", category);
            return List.of();
        }

        int safeCount = Math.max(1, Math.min(count, 50));
        String prompt = buildPrompt(category, safeCount);
        Map<String, Object> requestBody = Map.of(
                "contents", List.of(Map.of(
                        "parts", List.of(Map.of("text", prompt))
                )),
                "generationConfig", Map.of(
                        "temperature", 0.7,
                        "responseMimeType", "application/json"
                )
        );

        for (int attempt = 1; attempt <= MAX_PARSE_ATTEMPTS; attempt++) {
            String rawBody;
            try {
                rawBody = restClient.post()
                        .uri("/v1beta/models/{model}:generateContent", model)
                        .header("x-goog-api-key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .body(requestBody)
                        .exchange((request, response) -> {
                            int status = response.getStatusCode().value();
                            MediaType contentType = response.getHeaders().getContentType();
                            String bodyText = readBodyAsUtf8(response.getBody());
                            if (!response.getStatusCode().is2xxSuccessful()) {
                                String snippet = bodyText.length() > 240 ? bodyText.substring(0, 240) + "..." : bodyText;
                                throw new IllegalStateException("HTTP " + status + " (contentType=" + contentType + "): " + snippet);
                            }
                            if (contentType == null || MediaType.APPLICATION_OCTET_STREAM.isCompatibleWith(contentType)) {
                                log.debug("Gemini returned contentType={} (HTTP {}); parsing raw UTF-8 body", contentType, status);
                            }
                            return bodyText;
                        });
            } catch (Exception ex) {
                log.warn("Gemini API request failed for category '{}' (attempt {}/{}): {}",
                        category, attempt, MAX_PARSE_ATTEMPTS, ex.getMessage());
                return List.of();
            }

            List<String> parsed = parseWordsFromResponse(rawBody);
            if (!parsed.isEmpty()) {
                log.info("Gemini generated {} drawable words for category '{}' using model '{}'",
                        parsed.size(), category, model);
                return parsed;
            }

            log.warn("Gemini returned unparseable or empty word array for category '{}' (attempt {}/{})",
                    category, attempt, MAX_PARSE_ATTEMPTS);
        }

        return List.of();
    }

    List<String> parseWordsFromResponse(String rawBody) {
        if (rawBody == null || rawBody.isBlank()) {
            return List.of();
        }

        try {
            JsonNode root = objectMapper.readTree(rawBody);
            JsonNode textNode = root.path("candidates").path(0).path("content").path("parts").path(0).path("text");
            if (textNode.isMissingNode() || textNode.isNull()) {
                return List.of();
            }

            String text = stripMarkdownFences(textNode.asText());
            List<String> candidates = objectMapper.readValue(text, new TypeReference<List<String>>() {});
            return sanitizeWords(candidates);
        } catch (Exception ex) {
            log.debug("Failed to parse Gemini JSON response: {}", ex.getMessage());
            return List.of();
        }
    }

    static List<String> sanitizeWords(List<String> rawWords) {
        if (rawWords == null || rawWords.isEmpty()) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String item : rawWords) {
            if (item == null) {
                continue;
            }
            String cleaned = item.trim().toLowerCase(Locale.ROOT);
            if (DRAWABLE_WORD_PATTERN.matcher(cleaned).matches()) {
                unique.add(cleaned);
            }
        }
        return new ArrayList<>(unique);
    }

    private static String stripMarkdownFences(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline >= 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }

    private static String buildPrompt(String category, int count) {
        return "Generate " + count + " single English nouns for a Pictionary drawing game in the category '"
                + category + "'. Only concrete, drawable nouns between 3 and 12 characters. "
                + "No spaces, no hyphens, no duplicates. Return ONLY a valid JSON array of lowercase strings, "
                + "e.g. [\"elephant\",\"penguin\",\"giraffe\"].";
    }

    private static String readBodyAsUtf8(InputStream bodyStream) throws IOException {
        if (bodyStream == null) {
            return "";
        }
        return new String(bodyStream.readAllBytes(), StandardCharsets.UTF_8);
    }

    private static RestClient buildRestClient(String baseUrl, int timeoutMs) {
        int clampedTimeoutMs = Math.max(1000, timeoutMs);
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(Math.min(3000, clampedTimeoutMs)));
        requestFactory.setReadTimeout(Duration.ofMillis(clampedTimeoutMs));

        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }
}
