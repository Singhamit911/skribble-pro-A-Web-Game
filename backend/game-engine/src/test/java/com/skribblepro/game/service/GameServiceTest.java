package com.skribblepro.game.service;

import com.skribblepro.dto.game.GameSummaryResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GameServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    private GameService gameService;

    @BeforeEach
    void setUp() {
        gameService = new GameService(redisTemplate, messagingTemplate);
    }

    @Test
    @DisplayName("startGame creates game state in Redis and broadcasts game-state")
    void testStartGameSuccess() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        when(hashOperations.entries("room:XK92TZ")).thenReturn(Map.of(
                "hostGuestId", "host-1",
                "hostName", "Alice",
                "rounds", "3"
        ));

        GameSummaryResponse response = gameService.startGame("XK92TZ", "host-1");

        assertThat(response.roomCode()).isEqualTo("XK92TZ");
        assertThat(response.drawerGuestId()).isEqualTo("host-1");
        assertThat(response.status()).isEqualTo("IN_PROGRESS");
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameSummaryResponse.class));
    }

    @Test
    @DisplayName("startGame throws 403 Forbidden when called by non-host")
    void testStartGameNonHostForbidden() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries("room:XK92TZ")).thenReturn(Map.of(
                "hostGuestId", "host-1",
                "hostName", "Alice",
                "rounds", "3"
        ));

        assertThatThrownBy(() -> gameService.startGame("XK92TZ", "intruder-2"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Only the host can start the game");
    }
}
