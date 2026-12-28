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

        // Persist strokes only under an active UUID gameId (never mix roomCode into game:* keys)
        if (gameId != null && !gameId.isBlank()) {
            String cleanGameId = gameId.trim();
            String strokesKey = "game:" + cleanGameId + ":strokes";

            try {
                if ("clear".equalsIgnoreCase(stroke.type())) {
                    clearStrokes(cleanGameId);
                    log.info("Canvas cleared in room [{}] (game: {})", roomCode, cleanGameId);
                } else {
                    String strokeJson = objectMapper.writeValueAsString(stroke);
                    redisTemplate.opsForList().rightPush(strokesKey, strokeJson);
                    redisTemplate.expire(strokesKey, STROKES_TTL);
                }
            } catch (JsonProcessingException e) {
                log.error("Failed to serialize StrokeEvent for room [{}]", roomCode, e);
            }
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

    public void recordStrokeOnly(String gameId, StrokeEvent stroke) {
        if (gameId == null || gameId.isBlank() || stroke == null) return;
        recordStrokesOnly(gameId, List.of(stroke));
    }

    public void recordStrokesOnly(String gameId, List<StrokeEvent> strokes) {
        if (gameId == null || gameId.isBlank() || strokes == null || strokes.isEmpty()) return;
        String cleanGameId = gameId.trim();
        String strokesKey = "game:" + cleanGameId + ":strokes";
        var listOps = redisTemplate.opsForList();
        if (listOps == null) return;

        for (StrokeEvent stroke : strokes) {
            if (stroke == null) continue;
            try {
                String json = objectMapper.writeValueAsString(stroke);
                listOps.rightPush(strokesKey, json);
            } catch (JsonProcessingException e) {
                log.error("Failed to serialize sabotage StrokeEvent for game [{}]", cleanGameId, e);
            }
        }
        redisTemplate.expire(strokesKey, STROKES_TTL);
    }

    public boolean isDrawerFrozen(String gameId) {
        if (gameId == null || gameId.isBlank()) return false;
        return Boolean.TRUE.equals(redisTemplate.hasKey("game:" + gameId.trim() + ":frozen"));
    }

    public boolean isAuthorizedDrawer(String rawRoomCode, String gameId, String guestId) {
        if (guestId == null || guestId.isBlank()) return false;

        if (gameId != null && !gameId.isBlank()) {
            String stateKey = "game:" + gameId.trim() + ":state";
            String phase = (String) redisTemplate.opsForHash().get(stateKey, "phase");
            // When phase is tracked, drawing is only permitted during DRAWING phase
            if (phase != null && !phase.isBlank() && !"DRAWING".equalsIgnoreCase(phase)) {
                return false;
            }
            String drawerGuestId = (String) redisTemplate.opsForHash().get(stateKey, "drawerGuestId");
            if (drawerGuestId != null && !drawerGuestId.isBlank()) {
                return guestId.equals(drawerGuestId);
            }
        }

        return false;
    }
}
