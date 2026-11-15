package com.skribblepro.game.websocket;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;

import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WebSocketHandshakeInterceptorTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    @Mock
    private ServerHttpRequest request;

    @Mock
    private ServerHttpResponse response;

    @Mock
    private WebSocketHandler wsHandler;

    private WebSocketHandshakeInterceptor interceptor;

    @BeforeEach
    void setUp() {
        interceptor = new WebSocketHandshakeInterceptor(redisTemplate);
    }

    @Test
    @DisplayName("Should accept handshake when valid session token and room are provided")
    void testValidSessionHandshake() {
        when(request.getURI()).thenReturn(URI.create("http://localhost:8080/ws?token=valid-token&room=xk92tz"));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries("session:valid-token")).thenReturn(Map.of(
                "guestId", "guest-123",
                "name", "Alice",
                "color", "#FF6B6B"
        ));

        Map<String, Object> attributes = new HashMap<>();
        boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

        assertThat(result).isTrue();
        assertThat(attributes.get("guestId")).isEqualTo("guest-123");
        assertThat(attributes.get("guestName")).isEqualTo("Alice");
        assertThat(attributes.get("guestColor")).isEqualTo("#FF6B6B");
        assertThat(attributes.get("roomCode")).isEqualTo("XK92TZ");
        verify(redisTemplate).expire(eq("session:valid-token"), any(Duration.class));
    }

    @Test
    @DisplayName("Should reject handshake with 401 when token query param is missing")
    void testMissingToken() {
        when(request.getURI()).thenReturn(URI.create("http://localhost:8080/ws?room=xk92tz"));

        Map<String, Object> attributes = new HashMap<>();
        boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

        assertThat(result).isFalse();
        verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("Should reject handshake with 401 when token is not found in Redis")
    void testExpiredOrInvalidToken() {
        when(request.getURI()).thenReturn(URI.create("http://localhost:8080/ws?token=invalid-token&room=xk92tz"));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries("session:invalid-token")).thenReturn(Map.of());

        Map<String, Object> attributes = new HashMap<>();
        boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

        assertThat(result).isFalse();
        verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }
}
