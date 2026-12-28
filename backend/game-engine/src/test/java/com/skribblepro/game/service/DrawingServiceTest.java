package com.skribblepro.game.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skribblepro.dto.StrokeEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DrawingServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ListOperations<String, String> listOperations;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private DrawingService drawingService;

    @BeforeEach
    void setUp() {
        drawingService = new DrawingService(redisTemplate, messagingTemplate, objectMapper);
    }

    @Test
    @DisplayName("saveAndBroadcastStroke stores draw event in Redis and broadcasts")
    void testSaveAndBroadcastDrawStroke() {
        when(redisTemplate.opsForList()).thenReturn(listOperations);

        StrokeEvent stroke = StrokeEvent.draw(0.1, 0.2, 0.3, 0.4, "#FF0000", 5);
        drawingService.saveAndBroadcastStroke("XK92TZ", "game-123", stroke);

        verify(listOperations).rightPush(eq("game:game-123:strokes"), contains("#FF0000"));
        verify(redisTemplate).expire(eq("game:game-123:strokes"), any(Duration.class));
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/strokes"), eq(stroke));
    }

    @Test
    @DisplayName("saveAndBroadcastStroke with clear deletes stroke history in Redis and broadcasts")
    void testSaveAndBroadcastClearStroke() {
        StrokeEvent clear = StrokeEvent.clear();
        drawingService.saveAndBroadcastStroke("XK92TZ", "game-123", clear);

        verify(redisTemplate).delete("game:game-123:strokes");
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/strokes"), eq(clear));
    }

    @Test
    @DisplayName("getStrokes deserializes Redis list into StrokeEvent list")
    void testGetStrokes() {
        when(redisTemplate.opsForList()).thenReturn(listOperations);
        when(listOperations.range("game:game-123:strokes", 0, -1)).thenReturn(List.of(
                "{\"x1\":0.1,\"y1\":0.2,\"x2\":0.3,\"y2\":0.4,\"color\":\"#FF0000\",\"brushSize\":5,\"type\":\"draw\"}"
        ));

        List<StrokeEvent> strokes = drawingService.getStrokes("game-123");

        assertThat(strokes).hasSize(1);
        assertThat(strokes.get(0).color()).isEqualTo("#FF0000");
        assertThat(strokes.get(0).brushSize()).isEqualTo(5);
    }

    @Test
    @DisplayName("isAuthorizedDrawer validates active drawer during DRAWING phase")
    void testIsAuthorizedDrawerFromGameState() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get("game:game-123:state", "phase")).thenReturn("DRAWING");
        when(hashOperations.get("game:game-123:state", "drawerGuestId")).thenReturn("drawer-1");

        boolean isAuthorized = drawingService.isAuthorizedDrawer("XK92TZ", "game-123", "drawer-1");
        boolean isNotAuthorized = drawingService.isAuthorizedDrawer("XK92TZ", "game-123", "guesser-2");

        assertThat(isAuthorized).isTrue();
        assertThat(isNotAuthorized).isFalse();
    }

    @Test
    @DisplayName("isAuthorizedDrawer rejects drawing outside DRAWING phase")
    void testIsAuthorizedDrawerRejectsOutsideDrawingPhase() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get("game:game-123:state", "phase")).thenReturn("PICKING");

        assertThat(drawingService.isAuthorizedDrawer("XK92TZ", "game-123", "drawer-1")).isFalse();
    }

    @Test
    @DisplayName("recordStrokeOnly persists erase_rect without broadcasting and isDrawerFrozen checks Redis")
    void testRecordStrokeOnlyAndFreezeCheck() {
        when(redisTemplate.opsForList()).thenReturn(listOperations);

        drawingService.recordStrokeOnly("game-123", StrokeEvent.eraseRect(0.1, 0.2, 0.5, 0.52));

        verify(listOperations).rightPush(eq("game:game-123:strokes"), contains("erase_rect"));
        verify(redisTemplate).expire(eq("game:game-123:strokes"), any(Duration.class));
        verify(messagingTemplate, org.mockito.Mockito.never()).convertAndSend(any(String.class), any(Object.class));

        when(redisTemplate.hasKey("game:game-123:frozen")).thenReturn(true);
        assertThat(drawingService.isDrawerFrozen("game-123")).isTrue();
    }
}
