package com.skribblepro.game.controller;

import com.skribblepro.dto.StrokeEvent;
import com.skribblepro.dto.game.SocketErrorMessage;
import com.skribblepro.game.service.DrawingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

import java.util.Map;

@Controller
public class DrawingController {

    private static final Logger log = LoggerFactory.getLogger(DrawingController.class);

    private final DrawingService drawingService;
    private final SimpMessagingTemplate messagingTemplate;
    private final StringRedisTemplate redisTemplate;

    public DrawingController(DrawingService drawingService,
                             SimpMessagingTemplate messagingTemplate,
                             StringRedisTemplate redisTemplate) {
        this.drawingService = drawingService;
        this.messagingTemplate = messagingTemplate;
        this.redisTemplate = redisTemplate;
    }

    @MessageMapping("/room/{roomCode}/draw")
    public void handleStroke(@Payload StrokeEvent stroke,
                             @DestinationVariable String roomCode,
                             SimpMessageHeaderAccessor accessor) {
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes == null) {
            log.warn("Stroke rejected: session attributes missing for room [{}]", roomCode);
            return;
        }

        String senderGuestId = (String) sessionAttributes.get("guestId");
        if (senderGuestId == null || senderGuestId.isBlank()) {
            log.warn("Stroke rejected: guestId missing in session attributes for room [{}]", roomCode);
            return;
        }

        String normalizedRoomCode = roomCode.trim().toUpperCase();
        String gameId = (String) redisTemplate.opsForValue().get("room:" + normalizedRoomCode + ":gameId");

        // 1. Validate if sender is the active drawer
        if (!drawingService.isAuthorizedDrawer(normalizedRoomCode, gameId, senderGuestId)) {
            log.warn("Unauthorized draw attempt in room [{}] by player ({})", normalizedRoomCode, senderGuestId);
            messagingTemplate.convertAndSendToUser(
                    senderGuestId,
                    "/queue/errors",
                    new SocketErrorMessage("UNAUTHORIZED_DRAWER", "Only the active drawer can draw on the canvas")
            );
            return;
        }

        // 2. Reject strokes while drawer is frozen by a Freeze sabotage
        if (drawingService.isDrawerFrozen(gameId)) {
            messagingTemplate.convertAndSendToUser(
                    senderGuestId,
                    "/queue/errors",
                    new SocketErrorMessage("DRAWER_FROZEN", "Your canvas is frozen for a moment!")
            );
            return;
        }

        // 3. Persist to Redis & broadcast to /topic/room/{roomCode}/strokes
        drawingService.saveAndBroadcastStroke(normalizedRoomCode, gameId, stroke);
    }
}
