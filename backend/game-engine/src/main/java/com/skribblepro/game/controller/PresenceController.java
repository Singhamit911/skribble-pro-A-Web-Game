package com.skribblepro.game.controller;

import com.skribblepro.game.service.PresenceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.stereotype.Controller;

import java.util.Map;

@Controller
public class PresenceController {

    private static final Logger log = LoggerFactory.getLogger(PresenceController.class);

    private final PresenceService presenceService;

    public PresenceController(PresenceService presenceService) {
        this.presenceService = presenceService;
    }

    @MessageMapping("/room/{roomCode}/ready")
    public void toggleReady(@DestinationVariable String roomCode, SimpMessageHeaderAccessor headerAccessor) {
        Map<String, Object> attributes = headerAccessor.getSessionAttributes();
        if (attributes != null) {
            String guestId = (String) attributes.get("guestId");
            if (guestId != null) {
                log.info("Received toggle ready request for room [{}] from player ({})", roomCode, guestId);
                presenceService.toggleReady(roomCode, guestId);
                return;
            }
        }
        log.warn("Toggle ready rejected for room [{}]: missing guestId in session attributes", roomCode);
    }

    @MessageMapping("/room/{roomCode}/join")
    public void joinRoom(@DestinationVariable String roomCode, SimpMessageHeaderAccessor headerAccessor) {
        Map<String, Object> attributes = headerAccessor.getSessionAttributes();
        if (attributes != null) {
            String guestId = (String) attributes.get("guestId");
            String name = (String) attributes.get("guestName");
            String color = (String) attributes.getOrDefault("guestColor", "#FF6B6B");

            if (guestId != null && name != null) {
                log.info("Received explicit STOMP join for room [{}] from player '{}' ({})", roomCode, name, guestId);
                presenceService.handlePlayerConnected(roomCode, guestId, name, color);
                return;
            }
        }
        log.warn("STOMP join rejected for room [{}]: missing session attributes", roomCode);
    }
}
