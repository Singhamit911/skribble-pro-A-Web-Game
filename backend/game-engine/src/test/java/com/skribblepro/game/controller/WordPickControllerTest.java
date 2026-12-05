package com.skribblepro.game.controller;

import com.skribblepro.dto.game.WordPickRequest;
import com.skribblepro.game.service.GameService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;

import java.util.Map;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WordPickControllerTest {

    @Mock
    private GameService gameService;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private SimpMessageHeaderAccessor accessor;

    private WordPickController controller;

    @BeforeEach
    void setUp() {
        controller = new WordPickController(gameService, redisTemplate);
    }

    @Test
    @DisplayName("pickWord delegates to gameService.drawerPickedWord with normalized room gameId")
    void testPickWord() {
        when(accessor.getSessionAttributes()).thenReturn(Map.of("guestId", "drawer-1"));
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn("game-123");

        controller.pickWord(new WordPickRequest("dragon"), "xk92tz", accessor);

        verify(gameService).drawerPickedWord("game-123", "drawer-1", "dragon");
    }
}
