package com.skribblepro.game.service;

import com.skribblepro.dto.room.RoomPlayerDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PresenceServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    private PresenceService presenceService;

    @BeforeEach
    void setUp() {
        presenceService = new PresenceService(redisTemplate, messagingTemplate);
    }

    @Test
    @DisplayName("getPlayers parses Redis hashes, designates host and ready states")
    void testGetPlayers() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get("room:XK92TZ", "hostGuestId")).thenReturn("host-1");
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "host-1", "Alice|#FF6B6B",
                "player-2", "Bob|#4ECDC4"
        ));
        when(hashOperations.entries("room:XK92TZ:ready")).thenReturn(Map.of(
                "player-2", "true"
        ));

        List<RoomPlayerDto> players = presenceService.getPlayers("XK92TZ");

        assertThat(players).hasSize(2);
        // Host should be first
        RoomPlayerDto host = players.get(0);
        assertThat(host.guestId()).isEqualTo("host-1");
        assertThat(host.name()).isEqualTo("Alice");
        assertThat(host.isHost()).isTrue();
        assertThat(host.ready()).isTrue(); // host is always ready

        RoomPlayerDto guesser = players.get(1);
        assertThat(guesser.guestId()).isEqualTo("player-2");
        assertThat(guesser.name()).isEqualTo("Bob");
        assertThat(guesser.isHost()).isFalse();
        assertThat(guesser.ready()).isTrue();
    }

    @Test
    @DisplayName("broadcastPlayers sends player list to /topic/room/{roomCode}/players")
    void testBroadcastPlayers() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get("room:XK92TZ", "hostGuestId")).thenReturn("host-1");
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "host-1", "Alice|#FF6B6B"
        ));
        when(hashOperations.entries("room:XK92TZ:ready")).thenReturn(Map.of());

        presenceService.broadcastPlayers("XK92TZ");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<RoomPlayerDto>> captor = ArgumentCaptor.forClass(List.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/players"), captor.capture());

        List<RoomPlayerDto> sent = captor.getValue();
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).name()).isEqualTo("Alice");
    }

    @Test
    @DisplayName("toggleReady toggles false to true, stores in Redis, and broadcasts")
    void testToggleReadyFromFalseToTrue() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get("room:XK92TZ:ready", "player-2")).thenReturn(null);
        when(hashOperations.get("room:XK92TZ", "hostGuestId")).thenReturn("host-1");
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "host-1", "Alice|#FF6B6B",
                "player-2", "Bob|#4ECDC4"
        ));
        when(hashOperations.entries("room:XK92TZ:ready")).thenReturn(Map.of("player-2", "true"));

        presenceService.toggleReady("XK92TZ", "player-2");

        verify(hashOperations).put("room:XK92TZ:ready", "player-2", "true");
        verify(redisTemplate).expire(eq("room:XK92TZ:ready"), any(Duration.class));
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/players"), any(List.class));
    }

    @Test
    @DisplayName("handlePlayerConnected adds player to Redis and updates playerCount")
    void testHandlePlayerConnected() {
        when(redisTemplate.hasKey("room:XK92TZ")).thenReturn(true);
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "host-1", "Alice|#FF6B6B",
                "player-2", "Bob|#4ECDC4"
        ));
        when(hashOperations.get("room:XK92TZ", "hostGuestId")).thenReturn("host-1");
        when(hashOperations.entries("room:XK92TZ:ready")).thenReturn(Map.of());

        presenceService.handlePlayerConnected("XK92TZ", "player-2", "Bob", "#4ECDC4");

        verify(hashOperations).put("room:XK92TZ:players", "player-2", "Bob|#4ECDC4");
        verify(hashOperations).put("room:XK92TZ", "playerCount", "2");
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/players"), any(List.class));
    }

    @Test
    @DisplayName("handlePlayerDisconnected elects new host if host leaves")
    void testHandlePlayerDisconnectedElectsNewHost() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "player-2", "Bob|#4ECDC4"
        ));
        when(hashOperations.get("room:XK92TZ", "hostGuestId")).thenReturn("host-1");
        when(hashOperations.entries("room:XK92TZ:ready")).thenReturn(Map.of());

        presenceService.handlePlayerDisconnected("XK92TZ", "host-1");

        verify(hashOperations).delete("room:XK92TZ:players", "host-1");
        verify(hashOperations).delete("room:XK92TZ:ready", "host-1");
        verify(hashOperations).put("room:XK92TZ", "hostGuestId", "player-2");
        verify(hashOperations).put("room:XK92TZ", "hostName", "Bob");
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/players"), any(List.class));
    }

    @Test
    @DisplayName("handlePlayerDisconnected cleans up Redis keys when last player leaves")
    void testHandlePlayerDisconnectedCleansUpEmptyRoom() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of());

        presenceService.handlePlayerDisconnected("XK92TZ", "last-player");

        verify(hashOperations).delete("room:XK92TZ:players", "last-player");
        verify(hashOperations).delete("room:XK92TZ:ready", "last-player");
        verify(redisTemplate).delete("room:XK92TZ");
        verify(redisTemplate).delete("room:XK92TZ:players");
        verify(redisTemplate).delete("room:XK92TZ:ready");
    }

    @Test
    @DisplayName("getPlayers safely parses player names containing pipe delimiters")
    void testGetPlayersParsesPipeInName() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get("room:XK92TZ", "hostGuestId")).thenReturn("host-1");
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "host-1", "Al|Ice|#123456"
        ));
        when(hashOperations.entries("room:XK92TZ:ready")).thenReturn(Map.of());

        List<RoomPlayerDto> players = presenceService.getPlayers("XK92TZ");

        assertThat(players).hasSize(1);
        assertThat(players.get(0).name()).isEqualTo("Al|Ice");
        assertThat(players.get(0).color()).isEqualTo("#123456");
    }

    @Test
    @DisplayName("sole host WS disconnect does not mark waiting room FINISHED and reconnect rehydrates it")
    void testSoleHostDisconnectKeepsWaitingRoomAndRehydratesOnReconnect() {
        RoomClientService roomClientService = mock(RoomClientService.class);
        PresenceService syncedPresenceService = new PresenceService(redisTemplate, messagingTemplate, roomClientService);

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of());
        when(hashOperations.get("room:XK92TZ", "status")).thenReturn("WAITING");

        syncedPresenceService.handlePlayerDisconnected("XK92TZ", "host-1");

        verify(roomClientService).syncPlayerDisconnected("XK92TZ", "host-1", null, null, false);

        when(redisTemplate.hasKey("room:XK92TZ")).thenReturn(false);
        when(roomClientService.rehydrateRoomIfActive("XK92TZ")).thenReturn(true);
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of("host-1", "Alice|#FF6B6B"));

        syncedPresenceService.handlePlayerConnected("XK92TZ", "host-1", "Alice", "#FF6B6B");

        verify(roomClientService).rehydrateRoomIfActive("XK92TZ");
        verify(roomClientService).syncPlayerConnected("XK92TZ", "host-1", "Alice", "#FF6B6B");
    }
}
