package com.skribblepro.game.websocket;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.util.Map;

@Component
public class WebSocketHandshakeInterceptor implements HandshakeInterceptor {

    private static final Logger log = LoggerFactory.getLogger(WebSocketHandshakeInterceptor.class);
    private static final Duration SESSION_TTL = Duration.ofHours(24);

    private final StringRedisTemplate redisTemplate;

    public WebSocketHandshakeInterceptor(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request,
                                   ServerHttpResponse response,
                                   WebSocketHandler wsHandler,
                                   Map<String, Object> attributes) {
        var queryParams = UriComponentsBuilder.fromUri(request.getURI()).build().getQueryParams();
        String token = queryParams.getFirst("token");
        String room = queryParams.getFirst("room");

        if (token == null || token.isBlank()) {
            log.warn("WebSocket handshake rejected: missing 'token' parameter");
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }

        String sessionKey = "session:" + token.trim();
        Map<Object, Object> sessionData = redisTemplate.opsForHash().entries(sessionKey);

        if (sessionData == null || sessionData.isEmpty() || !sessionData.containsKey("guestId")) {
            log.warn("WebSocket handshake rejected: invalid or expired session token [{}]", token);
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }

        String guestId = (String) sessionData.get("guestId");
        String name = (String) sessionData.get("name");
        String color = (String) sessionData.getOrDefault("color", "#FF6B6B");

        attributes.put("guestId", guestId);
        attributes.put("guestName", name);
        attributes.put("guestColor", color);

        if (room != null && !room.isBlank()) {
            attributes.put("roomCode", room.trim().toUpperCase());
        }

        // Slide session TTL
        redisTemplate.expire(sessionKey, SESSION_TTL);

        log.info("WebSocket handshake accepted for guest '{}' ({}) in room [{}]", name, guestId, room);
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request,
                               ServerHttpResponse response,
                               WebSocketHandler wsHandler,
                               Exception exception) {
        // No-op after handshake
    }
}
