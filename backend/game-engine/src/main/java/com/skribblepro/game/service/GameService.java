package com.skribblepro.game.service;

import com.skribblepro.dto.game.GameSummaryResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

@Service
public class GameService {

    private static final Logger log = LoggerFactory.getLogger(GameService.class);
    private static final Duration GAME_TTL = Duration.ofHours(4);

    private final StringRedisTemplate redisTemplate;
    private final SimpMessagingTemplate messagingTemplate;

    public GameService(StringRedisTemplate redisTemplate, SimpMessagingTemplate messagingTemplate) {
        this.redisTemplate = redisTemplate;
        this.messagingTemplate = messagingTemplate;
    }

    public GameSummaryResponse startGame(String rawRoomCode, String callerGuestId) {
        if (rawRoomCode == null || rawRoomCode.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Room code is required");
        }
        if (callerGuestId == null || callerGuestId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Caller identity required");
        }

        String roomCode = rawRoomCode.trim().toUpperCase();
        String roomKey = "room:" + roomCode;
        Map<Object, Object> roomData = redisTemplate.opsForHash().entries(roomKey);

        if (roomData == null || roomData.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Room not found: " + roomCode);
        }

        String hostGuestId = (String) roomData.get("hostGuestId");
        if (!callerGuestId.equals(hostGuestId)) {
            log.warn("Non-host ({}) attempted to start game in room [{}]", callerGuestId, roomCode);
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the host can start the game");
        }

        String hostName = (String) roomData.getOrDefault("hostName", "Host");
        int totalRounds = Integer.parseInt((String) roomData.getOrDefault("rounds", "3"));

        UUID gameId = UUID.randomUUID();
        String gameKey = "game:" + gameId + ":state";

        Map<String, String> gameState = Map.of(
                "id", gameId.toString(),
                "roomCode", roomCode,
                "status", "IN_PROGRESS",
                "drawerGuestId", hostGuestId,
                "drawerName", hostName,
                "currentRound", "1",
                "totalRounds", String.valueOf(totalRounds)
        );

        redisTemplate.opsForHash().putAll(gameKey, gameState);
        redisTemplate.expire(gameKey, GAME_TTL);

        // Link room to active game
        redisTemplate.opsForValue().set("room:" + roomCode + ":gameId", gameId.toString(), GAME_TTL);
        redisTemplate.opsForHash().put(roomKey, "status", "IN_PROGRESS");
        redisTemplate.expire(roomKey, GAME_TTL);

        GameSummaryResponse response = new GameSummaryResponse(
                gameId,
                roomCode,
                "IN_PROGRESS",
                hostGuestId,
                hostName,
                1,
                totalRounds
        );

        log.info("Started game [{}] in room [{}]. Initial drawer: '{}' ({})", gameId, roomCode, hostName, hostGuestId);

        // Broadcast to all room subscribers on /topic/room/{roomCode}/game-state
        messagingTemplate.convertAndSend("/topic/room/" + roomCode + "/game-state", response);
        return response;
    }

    public GameSummaryResponse getGame(String gameIdStr) {
        if (gameIdStr == null || gameIdStr.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Game ID is required");
        }

        String gameKey = "game:" + gameIdStr.trim() + ":state";
        Map<Object, Object> data = redisTemplate.opsForHash().entries(gameKey);

        if (data == null || data.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Game not found: " + gameIdStr);
        }

        return new GameSummaryResponse(
                UUID.fromString((String) data.get("id")),
                (String) data.get("roomCode"),
                (String) data.get("status"),
                (String) data.get("drawerGuestId"),
                (String) data.get("drawerName"),
                Integer.parseInt((String) data.getOrDefault("currentRound", "1")),
                Integer.parseInt((String) data.getOrDefault("totalRounds", "3"))
        );
    }
}
