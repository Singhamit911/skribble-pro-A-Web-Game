package com.skribblepro.game.controller;

import com.skribblepro.dto.game.WordPickRequest;
import com.skribblepro.game.service.GameService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.stereotype.Controller;

import java.util.Map;

@Controller
public class WordPickController {

    private static final Logger log = LoggerFactory.getLogger(WordPickController.class);

    private final GameService gameService;
    private final StringRedisTemplate redisTemplate;

    public WordPickController(GameService gameService, StringRedisTemplate redisTemplate) {
        this.gameService = gameService;
        this.redisTemplate = redisTemplate;
    }

    @MessageMapping("/room/{roomCode}/word-pick")
    public void pickWord(@Payload WordPickRequest request,
                         @DestinationVariable String roomCode,
                         SimpMessageHeaderAccessor accessor) {
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes == null || request == null || request.word() == null) {
            return;
        }

        String guestId = (String) sessionAttributes.get("guestId");
        if (guestId == null || guestId.isBlank()) {
            log.warn("Word pick rejected for room [{}]: missing guestId", roomCode);
            return;
        }

        String normalizedRoomCode = roomCode.trim().toUpperCase();
        String gameId = redisTemplate.opsForValue().get("room:" + normalizedRoomCode + ":gameId");
        if (gameId == null || gameId.isBlank()) {
            log.warn("Word pick rejected for room [{}]: no active gameId", normalizedRoomCode);
            return;
        }

        log.info("Received word pick in room [{}] from drawer ({})", normalizedRoomCode, guestId);
        gameService.drawerPickedWord(gameId, guestId, request.word());
    }
}
