package com.skribblepro.game.websocket;

import com.skribblepro.game.service.GameService;
import com.skribblepro.game.service.PresenceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class WebSocketEventListener {

    private static final Logger log = LoggerFactory.getLogger(WebSocketEventListener.class);
    private static final Pattern ROOM_PLAYERS_TOPIC = Pattern.compile("^/topic/room/([A-Za-z0-9]+)/players$");

    private final PresenceService presenceService;
    private final GameService gameService;

    public WebSocketEventListener(PresenceService presenceService, GameService gameService) {
        this.presenceService = presenceService;
        this.gameService = gameService;
    }

    @EventListener
    public void handleSessionConnected(SessionConnectedEvent event) {
        StompHeaderAccessor headerAccessor = StompHeaderAccessor.wrap(event.getMessage());
        Map<String, Object> attributes = headerAccessor.getSessionAttributes();

        if (attributes != null) {
            String guestId = (String) attributes.get("guestId");
            String name = (String) attributes.get("guestName");
            String roomCode = (String) attributes.get("roomCode");
            log.info("STOMP connection established: guest '{}' ({}) sessionId={}", name, guestId, headerAccessor.getSessionId());

            if (roomCode != null && guestId != null) {
                String color = (String) attributes.getOrDefault("guestColor", "#FF6B6B");
                presenceService.handlePlayerConnected(roomCode, guestId, name, color);
                gameService.onPlayerConnected(roomCode, guestId);
            }
        }
    }

    @EventListener
    public void handleSessionSubscribe(SessionSubscribeEvent event) {
        StompHeaderAccessor headerAccessor = StompHeaderAccessor.wrap(event.getMessage());
        String destination = headerAccessor.getDestination();

        if (destination != null) {
            Matcher matcher = ROOM_PLAYERS_TOPIC.matcher(destination);
            if (matcher.matches()) {
                String roomCode = matcher.group(1);
                Map<String, Object> attributes = headerAccessor.getSessionAttributes();
                if (attributes != null) {
                    // Populate roomCode only if not already set during handshake
                    attributes.putIfAbsent("roomCode", roomCode.toUpperCase());
                    String guestId = (String) attributes.get("guestId");
                    String name = (String) attributes.get("guestName");
                    String color = (String) attributes.getOrDefault("guestColor", "#FF6B6B");

                    if (guestId != null && name != null) {
                        presenceService.handlePlayerConnected(roomCode, guestId, name, color);
                        gameService.onPlayerConnected(roomCode, guestId);
                    } else {
                        presenceService.broadcastPlayers(roomCode);
                    }
                } else {
                    presenceService.broadcastPlayers(roomCode);
                }
            }
        }
    }

    @EventListener
    public void handleSessionDisconnect(SessionDisconnectEvent event) {
        StompHeaderAccessor headerAccessor = StompHeaderAccessor.wrap(event.getMessage());
        Map<String, Object> attributes = headerAccessor.getSessionAttributes();

        if (attributes != null) {
            String guestId = (String) attributes.get("guestId");
            String name = (String) attributes.get("guestName");
            String roomCode = (String) attributes.get("roomCode");

            log.info("STOMP disconnected: guest '{}' ({}) sessionId={}", name, guestId, headerAccessor.getSessionId());

            if (roomCode != null && guestId != null) {
                presenceService.handlePlayerDisconnected(roomCode, guestId);
                gameService.onPlayerDisconnected(roomCode, guestId, name);
            }
        }
    }
}
