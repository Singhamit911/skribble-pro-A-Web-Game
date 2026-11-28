package com.skribblepro.game.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skribblepro.dto.StrokeEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
public class DrawingService {

    private static final Logger log = LoggerFactory.getLogger(DrawingService.class);
    private static final Duration STROKES_TTL = Duration.ofMinutes(30);

    private final StringRedisTemplate redisTemplate;
    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper;

    public DrawingService(StringRedisTemplate redisTemplate,
                          SimpMessagingTemplate messagingTemplate,
                          ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.messagingTemplate = messagingTemplate;
        this.objectMapper = objectMapper;
    }

    public void saveAndBroadcastStroke(String rawRoomCode, String gameId, StrokeEvent stroke) {
        if (rawRoomCode == null || stroke == null) return;
        String roomCode = rawRoomCode.trim().toUpperCase();
        String effectiveGameId = (gameId != null && !gameId.isBlank()) ? gameId.trim() : roomCode;
        String strokesKey = "game:" + effectiveGameId + ":strokes";

        try {
            if ("clear".equalsIgnoreCase(stroke.type())) {
                clearStrokes(effectiveGameId);
                log.info("Canvas cleared in room [{}] (game: {})", roomCode, effectiveGameId);
            } else {
                String strokeJson = objectMapper.writeValueAsString(stroke);
                redisTemplate.opsForList().rightPush(strokesKey, strokeJson);
                redisTemplate.expire(strokesKey, STROKES_TTL);
            }
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize StrokeEvent for room [{}]", roomCode, e);
        }

        // Broadcast to all room subscribers on /topic/room/{roomCode}/strokes
        messagingTemplate.convertAndSend("/topic/room/" + roomCode + "/strokes", stroke);
    }

    public List<StrokeEvent> getStrokes(String gameId) {
        if (gameId == null || gameId.isBlank()) return Collections.emptyList();
        String strokesKey = "game:" + gameId.trim() + ":strokes";

        List<String> rawStrokes = redisTemplate.opsForList().range(strokesKey, 0, -1);
        if (rawStrokes == null || rawStrokes.isEmpty()) {
            return Collections.emptyList();
        }

        List<StrokeEvent> strokes = new ArrayList<>(rawStrokes.size());
        for (String raw : rawStrokes) {
            try {
                strokes.add(objectMapper.readValue(raw, StrokeEvent.class));
            } catch (JsonProcessingException e) {
                log.warn("Failed to deserialize stroke event from Redis: {}", raw, e);
            }
        }
        return strokes;
    }

    public void clearStrokes(String gameId) {
        if (gameId == null || gameId.isBlank()) return;
        redisTemplate.delete("game:" + gameId.trim() + ":strokes");
    }

    public boolean isAuthorizedDrawer(String rawRoomCode, String gameId, String guestId) {
        if (guestId == null || guestId.isBlank()) return false;

        // 1. Check game state in Redis if gameId is present
        if (gameId != null && !gameId.isBlank()) {
            String drawerGuestId = (String) redisTemplate.opsForHash().get("game:" + gameId.trim() + ":state", "drawerGuestId");
            if (drawerGuestId != null && !drawerGuestId.isBlank()) {
                return guestId.equals(drawerGuestId);
            }
        }

        // 2. Fallback: check room host in Redis
        if (rawRoomCode != null && !rawRoomCode.isBlank()) {
            String roomCode = rawRoomCode.trim().toUpperCase();
            String hostGuestId = (String) redisTemplate.opsForHash().get("room:" + roomCode, "hostGuestId");
            if (hostGuestId != null && !hostGuestId.isBlank()) {
                return guestId.equals(hostGuestId);
            }
        }

        return false;
    }
}
