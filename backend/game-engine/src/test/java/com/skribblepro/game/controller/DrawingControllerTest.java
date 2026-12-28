package com.skribblepro.game.controller;

import com.skribblepro.dto.StrokeEvent;
import com.skribblepro.dto.game.SocketErrorMessage;
import com.skribblepro.game.service.DrawingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DrawingControllerTest {

    @Mock
    private DrawingService drawingService;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private SimpMessageHeaderAccessor accessor;

    private DrawingController controller;

    @BeforeEach
    void setUp() {
        controller = new DrawingController(drawingService, messagingTemplate, redisTemplate);
    }

    @Test
    @DisplayName("handleStroke allows authorized drawer to send stroke")
    void testAuthorizedDrawer() {
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("guestId", "drawer-1");
        when(accessor.getSessionAttributes()).thenReturn(attributes);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn("game-123");
        when(drawingService.isAuthorizedDrawer("XK92TZ", "game-123", "drawer-1")).thenReturn(true);

        StrokeEvent stroke = StrokeEvent.draw(0.1, 0.2, 0.3, 0.4, "#00FF00", 3);
        controller.handleStroke(stroke, "xk92tz", accessor);

        verify(drawingService).saveAndBroadcastStroke("XK92TZ", "game-123", stroke);
        verify(messagingTemplate, never()).convertAndSendToUser(any(), any(), any());
    }

    @Test
    @DisplayName("handleStroke rejects non-drawer and sends error to /user/queue/errors")
    void testUnauthorizedNonDrawer() {
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("guestId", "guesser-2");
        when(accessor.getSessionAttributes()).thenReturn(attributes);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn("game-123");
        when(drawingService.isAuthorizedDrawer("XK92TZ", "game-123", "guesser-2")).thenReturn(false);

        StrokeEvent stroke = StrokeEvent.draw(0.1, 0.2, 0.3, 0.4, "#00FF00", 3);
        controller.handleStroke(stroke, "xk92tz", accessor);

        verify(drawingService, never()).saveAndBroadcastStroke(any(), any(), any());

        ArgumentCaptor<SocketErrorMessage> captor = ArgumentCaptor.forClass(SocketErrorMessage.class);
        verify(messagingTemplate).convertAndSendToUser(eq("guesser-2"), eq("/queue/errors"), captor.capture());

        assertThat(captor.getValue().error()).isEqualTo("UNAUTHORIZED_DRAWER");
    }

    @Test
    @DisplayName("handleStroke blocks frozen drawer and sends DRAWER_FROZEN to /user/queue/errors")
    void testFrozenDrawerBlocked() {
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("guestId", "drawer-1");
        when(accessor.getSessionAttributes()).thenReturn(attributes);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn("game-123");
        when(drawingService.isAuthorizedDrawer("XK92TZ", "game-123", "drawer-1")).thenReturn(true);
        when(drawingService.isDrawerFrozen("game-123")).thenReturn(true);

        StrokeEvent stroke = StrokeEvent.draw(0.1, 0.2, 0.3, 0.4, "#FFFFFF", 6);
        controller.handleStroke(stroke, "XK92TZ", accessor);

        verify(drawingService, never()).saveAndBroadcastStroke(any(), any(), any());
        ArgumentCaptor<SocketErrorMessage> captor = ArgumentCaptor.forClass(SocketErrorMessage.class);
        verify(messagingTemplate).convertAndSendToUser(eq("drawer-1"), eq("/queue/errors"), captor.capture());
        assertThat(captor.getValue().error()).isEqualTo("DRAWER_FROZEN");
    }
}
