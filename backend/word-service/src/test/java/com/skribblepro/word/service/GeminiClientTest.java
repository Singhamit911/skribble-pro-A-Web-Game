package com.skribblepro.word.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.twice;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class GeminiClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("isConfigured returns false for blank or placeholder API keys")
    void testIsConfigured() {
        RestClient client = RestClient.builder().baseUrl("https://example.test").build();

        assertThat(new GeminiClient(client, objectMapper, "", "gemini-2.0-flash").isConfigured()).isFalse();
        assertThat(new GeminiClient(client, objectMapper, "   ", "gemini-2.0-flash").isConfigured()).isFalse();
        assertThat(new GeminiClient(client, objectMapper, "your_gemini_api_key_here", "gemini-2.0-flash").isConfigured()).isFalse();
        assertThat(new GeminiClient(client, objectMapper, "real-test-key", "gemini-2.0-flash").isConfigured()).isTrue();
    }

    @Test
    @DisplayName("generateWords parses JSON array, sends x-goog-api-key header, strips fences, and sanitizes duplicates")
    void testGenerateWordsSuccessAndSanitization() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GeminiClient geminiClient = new GeminiClient(builder.build(), objectMapper, "test-secret-key", "gemini-2.0-flash");

        String responseJson = """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{
                        "text": "```json\\n[\\"Penguin\\", \\"elephant\\", \\"penguin\\", \\"bad word\\", \\"a\\", \\"123\\", \\"giraffe\\"]\\n```"
                      }]
                    }
                  }]
                }
                """;

        server.expect(once(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "test-secret-key"))
                .andRespond(withSuccess(responseJson, MediaType.APPLICATION_JSON));

        List<String> words = geminiClient.generateWords("Animals", 5);

        assertThat(words).containsExactly("penguin", "elephant", "giraffe");
        server.verify();
    }

    @Test
    @DisplayName("generateWords retries once on JSON parse failure and succeeds on second response")
    void testGenerateWordsRetriesOnceOnParseFailure() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GeminiClient geminiClient = new GeminiClient(builder.build(), objectMapper, "test-secret-key", "gemini-2.0-flash");

        String badResponse = """
                { "candidates": [{ "content": { "parts": [{ "text": "not valid json" }] } }] }
                """;
        String goodResponse = """
                { "candidates": [{ "content": { "parts": [{ "text": "[\\"rocket\\", \\"planet\\", \\"comet\\"]" }] } }] }
                """;

        server.expect(twice(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent"))
                .andRespond(withSuccess(badResponse, MediaType.APPLICATION_JSON));

        // Reset server to test bad-then-good sequence
        RestClient.Builder builder2 = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com");
        MockRestServiceServer server2 = MockRestServiceServer.bindTo(builder2).build();
        GeminiClient retryClient = new GeminiClient(builder2.build(), objectMapper, "test-secret-key", "gemini-2.0-flash");

        server2.expect(once(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent"))
                .andRespond(withSuccess(badResponse, MediaType.APPLICATION_JSON));
        server2.expect(once(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent"))
                .andRespond(withSuccess(goodResponse, MediaType.APPLICATION_JSON));

        assertThat(geminiClient.generateWords("Tech", 3)).isEmpty();
        server.verify();

        assertThat(retryClient.generateWords("Tech", 3)).containsExactly("rocket", "planet", "comet");
        server2.verify();
    }

    @Test
    @DisplayName("generateWords returns empty list immediately on server error")
    void testGenerateWordsServerError() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GeminiClient geminiClient = new GeminiClient(builder.build(), objectMapper, "test-secret-key", "gemini-2.0-flash");

        server.expect(once(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent"))
                .andRespond(withServerError());

        assertThat(geminiClient.generateWords("Movies", 3)).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("generateWords parses UTF-8 JSON body even when content type is application/octet-stream")
    void testGenerateWordsAcceptsOctetStreamResponse() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GeminiClient geminiClient = new GeminiClient(builder.build(), objectMapper, "test-secret-key", "gemini-flash-lite-latest");

        String responseJson = """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{
                        "text": "[\\"onion\\", \\"cactus\\", \\"bucket\\"]"
                      }]
                    }
                  }]
                }
                """;

        server.expect(once(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-lite-latest:generateContent"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "test-secret-key"))
                .andExpect(header("Accept", MediaType.APPLICATION_JSON_VALUE))
                .andRespond(withSuccess(responseJson, MediaType.APPLICATION_OCTET_STREAM));

        List<String> words = geminiClient.generateWords("General", 3);

        assertThat(words).containsExactly("onion", "cactus", "bucket");
        server.verify();
    }
}
