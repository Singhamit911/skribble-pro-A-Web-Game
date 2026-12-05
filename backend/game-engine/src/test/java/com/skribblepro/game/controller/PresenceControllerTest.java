package com.skribblepro.game.controller;

import com.skribblepro.game.service.GameService;
import com.skribblepro.game.service.PresenceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;

import java.util.HashMap;
import java.util.Map;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PresenceControllerTest {

    @Mock
    private PresenceService presenceService;

    @Mock
    private GameService gameService;

    @Mock
    private SimpMessageHeaderAccessor headerAccessor;

    private PresenceController controller;

    @BeforeEach
    void setUp() {
        controller = new PresenceController(presenceService, gameService);
    }

    @Test
    @DisplayName("toggleReady calls presenceService with room code and guestId")
    void testToggleReady() {
        Map<String, Object> sessionAttributes = new HashMap<>();
        sessionAttributes.put("guestId", "guest-123");
        when(headerAccessor.getSessionAttributes()).thenReturn(sessionAttributes);

        controller.toggleReady("XK92TZ", headerAccessor);

        verify(presenceService).toggleReady("XK92TZ", "guest-123");
    }

    @Test
    @DisplayName("joinRoom calls presenceService handlePlayerConnected with session attributes")
    void testJoinRoom() {
        Map<String, Object> sessionAttributes = new HashMap<>();
        sessionAttributes.put("guestId", "guest-456");
        sessionAttributes.put("guestName", "Bob");
        sessionAttributes.put("guestColor", "#4ECDC4");
        when(headerAccessor.getSessionAttributes()).thenReturn(sessionAttributes);

        controller.joinRoom("XK92TZ", headerAccessor);

        verify(presenceService).handlePlayerConnected("XK92TZ", "guest-456", "Bob", "#4ECDC4");
        verify(gameService).onPlayerConnected("XK92TZ", "guest-456");
    }

    @Test
    @DisplayName("leaveRoom notifies PresenceService and GameService immediately")
    void testLeaveRoom() {
        Map<String, Object> sessionAttributes = new HashMap<>();
        sessionAttributes.put("guestId", "guest-123");
        sessionAttributes.put("guestName", "Alice");
        when(headerAccessor.getSessionAttributes()).thenReturn(sessionAttributes);

        controller.leaveRoom("XK92TZ", headerAccessor);

        verify(presenceService).handlePlayerDisconnected("XK92TZ", "guest-123");
        verify(gameService).handlePlayerLeft("XK92TZ", "guest-123", "Alice");
    }
}
