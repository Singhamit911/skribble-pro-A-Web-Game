package com.skribblepro.game.service;

import com.skribblepro.dto.PowerUpEvent;
import com.skribblepro.dto.StrokeEvent;
import com.skribblepro.dto.game.PowerUpStatusMessage;
import com.skribblepro.dto.game.SocketErrorMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PowerUpServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private DrawingService drawingService;

    private PowerUpService powerUpService;
    private String gameId;

    @BeforeEach
    void setUp() {
        gameId = UUID.randomUUID().toString();
        powerUpService = new PowerUpService(redisTemplate, messagingTemplate, drawingService, new Random(42L));
        lenient().when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    private void stubActiveDrawingRoom() {
        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(gameId);
        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "phase", "DRAWING",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "drawTime", "80",
                "blanks", "_ _ _ _ _"
        ));
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "drawer-1", "Alice|#FF6B6B",
                "guesser-2", "Bob|#4ECDC4"
        ));
    }

    @Test
    @DisplayName("initializeRoundPowerUps clears stale keys, sets guesser tokens and drawer powers, and pushes status")
    void testInitializeRoundPowerUps() {
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "drawer-1", "Alice|#FF6B6B",
                "guesser-2", "Bob|#4ECDC4"
        ));
        when(hashOperations.entries("game:" + gameId + ":player-meta")).thenReturn(Map.of(
                "drawer-1", "Alice|#FF6B6B",
                "guesser-2", "Bob|#4ECDC4",
                "left-3", "Charlie|#000000"
        ));

        powerUpService.initializeRoundPowerUps(gameId, "xk92tz", "drawer-1", 80);

        verify(redisTemplate).delete(anyList());
        verify(hashOperations).putAll(eq("game:" + gameId + ":drawer-powers"), eq(Map.of("shield", "1", "hint", "1")));
        verify(valueOperations).set(eq("game:" + gameId + ":tokens:guesser-2"), eq("2"), eq(Duration.ofSeconds(140)));

        ArgumentCaptor<PowerUpStatusMessage> drawerCaptor = ArgumentCaptor.forClass(PowerUpStatusMessage.class);
        verify(messagingTemplate).convertAndSendToUser(eq("drawer-1"), eq("/queue/power-ups"), drawerCaptor.capture());
        assertThat(drawerCaptor.getValue().drawer()).isTrue();
        assertThat(drawerCaptor.getValue().shieldAvailable()).isTrue();
        assertThat(drawerCaptor.getValue().hintAvailable()).isTrue();

        ArgumentCaptor<PowerUpStatusMessage> guesserCaptor = ArgumentCaptor.forClass(PowerUpStatusMessage.class);
        verify(messagingTemplate).convertAndSendToUser(eq("guesser-2"), eq("/queue/power-ups"), guesserCaptor.capture());
        assertThat(guesserCaptor.getValue().drawer()).isFalse();
        assertThat(guesserCaptor.getValue().tokensRemaining()).isEqualTo(2);
    }

    @Test
    @DisplayName("usePowerUp rejects attacks outside DRAWING phase")
    void testRejectOutsideDrawingPhase() {
        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(gameId);
        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "phase", "PICKING",
                "drawerGuestId", "drawer-1"
        ));

        powerUpService.usePowerUp("XK92TZ", "guesser-2", "Bob", "FREEZE");

        ArgumentCaptor<SocketErrorMessage> captor = ArgumentCaptor.forClass(SocketErrorMessage.class);
        verify(messagingTemplate).convertAndSendToUser(eq("guesser-2"), eq("/queue/errors"), captor.capture());
        assertThat(captor.getValue().error()).isEqualTo("POWERUP_INVALID_PHASE");
    }

    @Test
    @DisplayName("Guesser cannot use Shield/Hint and Drawer cannot use Freeze/Erase/FakeLines")
    void testRoleRestrictions() {
        stubActiveDrawingRoom();

        powerUpService.usePowerUp("XK92TZ", "guesser-2", "Bob", "SHIELD");
        ArgumentCaptor<SocketErrorMessage> guesserErr = ArgumentCaptor.forClass(SocketErrorMessage.class);
        verify(messagingTemplate).convertAndSendToUser(eq("guesser-2"), eq("/queue/errors"), guesserErr.capture());
        assertThat(guesserErr.getValue().error()).isEqualTo("NOT_ACTIVE_DRAWER");

        powerUpService.usePowerUp("XK92TZ", "drawer-1", "Alice", "FREEZE");
        ArgumentCaptor<SocketErrorMessage> drawerErr = ArgumentCaptor.forClass(SocketErrorMessage.class);
        verify(messagingTemplate).convertAndSendToUser(eq("drawer-1"), eq("/queue/errors"), drawerErr.capture());
        assertThat(drawerErr.getValue().error()).isEqualTo("DRAWER_CANNOT_SABOTAGE");
    }

    @Test
    @DisplayName("FREEZE consumes 1 token, acquires 13s immunity, sets 3s frozen key, and broadcasts")
    void testFreezeSuccess() {
        stubActiveDrawingRoom();
        when(valueOperations.get("game:" + gameId + ":tokens:guesser-2")).thenReturn("2", "1");
        when(valueOperations.decrement("game:" + gameId + ":tokens:guesser-2")).thenReturn(1L);
        when(redisTemplate.hasKey("game:" + gameId + ":shield-active")).thenReturn(false);
        when(redisTemplate.hasKey("game:" + gameId + ":frozen")).thenReturn(false);
        when(valueOperations.setIfAbsent("game:" + gameId + ":freeze-immunity", "true", Duration.ofSeconds(13)))
                .thenReturn(true);

        powerUpService.usePowerUp("XK92TZ", "guesser-2", "Bob", "FREEZE");

        verify(valueOperations).set("game:" + gameId + ":frozen", "true", Duration.ofSeconds(3));
        ArgumentCaptor<PowerUpEvent> eventCaptor = ArgumentCaptor.forClass(PowerUpEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/power-ups"), eventCaptor.capture());
        assertThat(eventCaptor.getValue().type()).isEqualTo("FREEZE");
        assertThat(eventCaptor.getValue().duration()).isEqualTo(3);
        assertThat(eventCaptor.getValue().targetDrawer()).isEqualTo("Alice");
    }

    @Test
    @DisplayName("FREEZE refunds token when drawer is in 10s immunity cooldown")
    void testFreezeImmunityRefundsToken() {
        stubActiveDrawingRoom();
        when(valueOperations.get("game:" + gameId + ":tokens:guesser-2")).thenReturn("2", "2");
        when(valueOperations.decrement("game:" + gameId + ":tokens:guesser-2")).thenReturn(1L);
        when(redisTemplate.hasKey("game:" + gameId + ":shield-active")).thenReturn(false);
        when(redisTemplate.hasKey("game:" + gameId + ":frozen")).thenReturn(false);
        when(valueOperations.setIfAbsent("game:" + gameId + ":freeze-immunity", "true", Duration.ofSeconds(13)))
                .thenReturn(false);

        powerUpService.usePowerUp("XK92TZ", "guesser-2", "Bob", "FREEZE");

        verify(valueOperations).increment("game:" + gameId + ":tokens:guesser-2");
        ArgumentCaptor<SocketErrorMessage> errCaptor = ArgumentCaptor.forClass(SocketErrorMessage.class);
        verify(messagingTemplate).convertAndSendToUser(eq("guesser-2"), eq("/queue/errors"), errCaptor.capture());
        assertThat(errCaptor.getValue().error()).isEqualTo("FREEZE_IMMUNITY");
        verify(messagingTemplate, never()).convertAndSend(eq("/topic/room/XK92TZ/power-ups"), any(PowerUpEvent.class));
    }

    @Test
    @DisplayName("ERASE acquires 8s cooldown, records erase_rect stroke for catch-up, and broadcasts normalized region")
    void testEraseSuccess() {
        stubActiveDrawingRoom();
        when(valueOperations.get("game:" + gameId + ":tokens:guesser-2")).thenReturn("2", "1");
        when(valueOperations.decrement("game:" + gameId + ":tokens:guesser-2")).thenReturn(1L);
        when(redisTemplate.hasKey("game:" + gameId + ":shield-active")).thenReturn(false);
        when(valueOperations.setIfAbsent("game:" + gameId + ":erase-cooldown", "true", Duration.ofSeconds(8)))
                .thenReturn(true);

        powerUpService.usePowerUp("XK92TZ", "guesser-2", "Bob", "ERASE");

        verify(drawingService).recordStrokeOnly(eq(gameId), any(StrokeEvent.class));
        ArgumentCaptor<PowerUpEvent> eventCaptor = ArgumentCaptor.forClass(PowerUpEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/power-ups"), eventCaptor.capture());
        PowerUpEvent evt = eventCaptor.getValue();
        assertThat(evt.type()).isEqualTo("ERASE");
        double area = evt.region().width() * evt.region().height();
        assertThat(area).isBetween(0.24, 0.31);
    }

    @Test
    @DisplayName("ERASE during 8s global cooldown refunds token and emits ERASE_COOLDOWN")
    void testEraseCooldownRefundsToken() {
        stubActiveDrawingRoom();
        when(valueOperations.get("game:" + gameId + ":tokens:guesser-2")).thenReturn("1", "1");
        when(valueOperations.decrement("game:" + gameId + ":tokens:guesser-2")).thenReturn(0L);
        when(redisTemplate.hasKey("game:" + gameId + ":shield-active")).thenReturn(false);
        when(valueOperations.setIfAbsent("game:" + gameId + ":erase-cooldown", "true", Duration.ofSeconds(8)))
                .thenReturn(false);

        powerUpService.usePowerUp("XK92TZ", "guesser-2", "Bob", "ERASE");

        verify(valueOperations).increment("game:" + gameId + ":tokens:guesser-2");
        ArgumentCaptor<SocketErrorMessage> errCaptor = ArgumentCaptor.forClass(SocketErrorMessage.class);
        verify(messagingTemplate).convertAndSendToUser(eq("guesser-2"), eq("/queue/errors"), errCaptor.capture());
        assertThat(errCaptor.getValue().error()).isEqualTo("ERASE_COOLDOWN");
    }

    @Test
    @DisplayName("FAKE_LINES generates 5 gray thin strokes, persists via DrawingService, and broadcasts")
    void testFakeLinesSuccess() {
        stubActiveDrawingRoom();
        when(valueOperations.get("game:" + gameId + ":tokens:guesser-2")).thenReturn("2", "1");
        when(valueOperations.decrement("game:" + gameId + ":tokens:guesser-2")).thenReturn(1L);
        when(redisTemplate.hasKey("game:" + gameId + ":shield-active")).thenReturn(false);

        powerUpService.usePowerUp("XK92TZ", "guesser-2", "Bob", "FAKE_LINES");

        verify(drawingService).recordStrokesOnly(eq(gameId), anyList());
        ArgumentCaptor<PowerUpEvent> captor = ArgumentCaptor.forClass(PowerUpEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/power-ups"), captor.capture());
        assertThat(captor.getValue().type()).isEqualTo("FAKE_LINES");
        assertThat(captor.getValue().strokes()).hasSize(5);
        assertThat(captor.getValue().strokes().get(0).color()).isEqualTo("#94A3B8");
        assertThat(captor.getValue().strokes().get(0).brushSize()).isEqualTo(3);
    }

    @Test
    @DisplayName("Guesser with 0 tokens left receives NO_TOKENS_LEFT without negative counter")
    void testNoTokensLeft() {
        stubActiveDrawingRoom();
        when(valueOperations.get("game:" + gameId + ":tokens:guesser-2")).thenReturn("0");

        powerUpService.usePowerUp("XK92TZ", "guesser-2", "Bob", "FREEZE");

        verify(valueOperations, never()).decrement(any());
        ArgumentCaptor<SocketErrorMessage> errCaptor = ArgumentCaptor.forClass(SocketErrorMessage.class);
        verify(messagingTemplate).convertAndSendToUser(eq("guesser-2"), eq("/queue/errors"), errCaptor.capture());
        assertThat(errCaptor.getValue().error()).isEqualTo("NO_TOKENS_LEFT");
    }

    @Test
    @DisplayName("Drawer SHIELD activates 6s shield and blocks subsequent guesser attack")
    void testShieldActivatesAndAbsorbsAttack() {
        stubActiveDrawingRoom();
        when(hashOperations.get("game:" + gameId + ":drawer-powers", "shield")).thenReturn("1");

        powerUpService.usePowerUp("XK92TZ", "drawer-1", "Alice", "SHIELD");

        verify(hashOperations).put("game:" + gameId + ":drawer-powers", "shield", "0");
        verify(valueOperations).set("game:" + gameId + ":shield-active", "true", Duration.ofSeconds(6));

        ArgumentCaptor<PowerUpEvent> shieldEvt = ArgumentCaptor.forClass(PowerUpEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/power-ups"), shieldEvt.capture());
        assertThat(shieldEvt.getValue().type()).isEqualTo("SHIELD_ACTIVATED");

        when(valueOperations.get("game:" + gameId + ":tokens:guesser-2")).thenReturn("2", "1");
        when(valueOperations.decrement("game:" + gameId + ":tokens:guesser-2")).thenReturn(1L);
        when(redisTemplate.hasKey("game:" + gameId + ":shield-active")).thenReturn(true);

        powerUpService.usePowerUp("XK92TZ", "guesser-2", "Bob", "FREEZE");

        ArgumentCaptor<PowerUpEvent> blockedCaptor = ArgumentCaptor.forClass(PowerUpEvent.class);
        verify(messagingTemplate, org.mockito.Mockito.times(2))
                .convertAndSend(eq("/topic/room/XK92TZ/power-ups"), blockedCaptor.capture());
        PowerUpEvent blocked = blockedCaptor.getAllValues().get(1);
        assertThat(blocked.type()).isEqualTo("SHIELD_BLOCKED");
        assertThat(blocked.message()).contains("Shield absorbed");
        verify(valueOperations, never()).set(eq("game:" + gameId + ":frozen"), any(), any());
    }

    @Test
    @DisplayName("Drawer HINT reveals one hidden letter, updates blanks in Redis, and rejects second use")
    void testHintRevealsLetterAndRejectsSecondUse() {
        stubActiveDrawingRoom();
        when(hashOperations.get("game:" + gameId + ":drawer-powers", "hint")).thenReturn("1", "0");
        when(valueOperations.get("game:" + gameId + ":word")).thenReturn("pizza");

        powerUpService.usePowerUp("XK92TZ", "drawer-1", "Alice", "HINT");

        verify(hashOperations).put("game:" + gameId + ":drawer-powers", "hint", "0");
        verify(hashOperations).put(eq("game:" + gameId + ":state"), eq("blanks"), any(String.class));

        ArgumentCaptor<PowerUpEvent> hintCaptor = ArgumentCaptor.forClass(PowerUpEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/power-ups"), hintCaptor.capture());
        assertThat(hintCaptor.getValue().type()).isEqualTo("HINT");
        assertThat(hintCaptor.getValue().blanks()).contains("_");
        assertThat(hintCaptor.getValue().blanks()).isNotEqualTo("_ _ _ _ _");

        powerUpService.usePowerUp("XK92TZ", "drawer-1", "Alice", "HINT");
        ArgumentCaptor<SocketErrorMessage> errCaptor = ArgumentCaptor.forClass(SocketErrorMessage.class);
        verify(messagingTemplate).convertAndSendToUser(eq("drawer-1"), eq("/queue/errors"), errCaptor.capture());
        assertThat(errCaptor.getValue().error()).isEqualTo("POWERUP_USED");
    }

    @Test
    @DisplayName("getPlayerStatus returns token counts and remaining TTLs from Redis")
    void testGetPlayerStatus() {
        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "phase", "DRAWING",
                "drawerGuestId", "drawer-1"
        ));
        when(valueOperations.get("game:" + gameId + ":tokens:guesser-2")).thenReturn("1");
        when(redisTemplate.getExpire("game:" + gameId + ":frozen", TimeUnit.SECONDS)).thenReturn(2L);
        when(redisTemplate.getExpire("game:" + gameId + ":shield-active", TimeUnit.SECONDS)).thenReturn(5L);
        when(redisTemplate.getExpire("game:" + gameId + ":freeze-immunity", TimeUnit.SECONDS)).thenReturn(11L);
        when(redisTemplate.getExpire("game:" + gameId + ":erase-cooldown", TimeUnit.SECONDS)).thenReturn(-2L);

        PowerUpStatusMessage status = powerUpService.getPlayerStatus(gameId, "guesser-2");

        assertThat(status.drawer()).isFalse();
        assertThat(status.tokensRemaining()).isEqualTo(1);
        assertThat(status.freezeRemainingSeconds()).isEqualTo(2);
        assertThat(status.shieldRemainingSeconds()).isEqualTo(5);
        assertThat(status.freezeImmunitySeconds()).isEqualTo(11);
        assertThat(status.eraseCooldownSeconds()).isZero();

        assertThatThrownBy(() -> powerUpService.getPlayerStatus("not-a-uuid", "guesser-2"))
                .isInstanceOf(ResponseStatusException.class);
    }
}
