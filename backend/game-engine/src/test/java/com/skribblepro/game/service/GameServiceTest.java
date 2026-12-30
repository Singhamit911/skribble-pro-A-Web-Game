package com.skribblepro.game.service;

import com.skribblepro.dto.GameStateEvent;
import com.skribblepro.dto.game.ChatMessageEvent;
import com.skribblepro.dto.game.GameSummaryResponse;
import com.skribblepro.dto.game.SocketErrorMessage;
import com.skribblepro.dto.game.WordPromptMessage;
import com.skribblepro.game.model.Game;
import com.skribblepro.game.model.GameRound;
import com.skribblepro.game.model.GameScore;
import com.skribblepro.game.repository.GameRepository;
import com.skribblepro.game.repository.GameRoundRepository;
import com.skribblepro.game.repository.GameScoreRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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
    private ListOperations<String, String> listOperations;

    @Mock
    private SetOperations<String, String> setOperations;

    @Mock
    private ZSetOperations<String, String> zSetOperations;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private WordClientService wordClientService;

    @Mock
    private DrawingService drawingService;

    @Mock
    private PresenceService presenceService;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameRoundRepository gameRoundRepository;

    @Mock
    private GameScoreRepository gameScoreRepository;

    private GameService gameService;

    @BeforeEach
    void setUp() {
        gameService = new GameService(
                redisTemplate,
                messagingTemplate,
                wordClientService,
                drawingService,
                presenceService,
                gameRepository,
                gameRoundRepository,
                gameScoreRepository
        );
    }

    @AfterEach
    void tearDown() {
        gameService.shutdownScheduler();
    }

    @Test
    @DisplayName("startGame creates game in Postgres, initializes Redis state, enters PICKING, and sends word choices")
    void testStartGameSuccess() {
        UUID roomId = UUID.randomUUID();
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForList()).thenReturn(listOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);

        when(wordClientService.fetchWords("Animals", 3)).thenReturn(List.of("penguin", "tiger", "whale"));
        when(listOperations.range(anyString(), eq(0L), eq(-1L))).thenReturn(List.of("host-1", "player-2"));

        // getGame & startRound state stubs
        when(hashOperations.entries(anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            if ("room:XK92TZ".equals(key)) {
                return Map.of(
                        "id", roomId.toString(),
                        "hostGuestId", "host-1",
                        "hostName", "Alice",
                        "rounds", "3",
                        "drawTime", "80",
                        "category", "Animals"
                );
            }
            if ("room:XK92TZ:players".equals(key)) {
                return Map.of(
                        "host-1", "Alice|#FF6B6B",
                        "player-2", "Bob|#4ECDC4"
                );
            }
            if ("room:XK92TZ:ready".equals(key)) {
                return Map.of("player-2", "true");
            }
            return Map.of(
                    "id", UUID.randomUUID().toString(),
                    "roomCode", "XK92TZ",
                    "status", "IN_PROGRESS",
                    "phase", "PICKING",
                    "drawerGuestId", "host-1",
                    "drawerName", "Alice",
                    "currentRound", "1",
                    "totalRounds", "3",
                    "category", "Animals",
                    "timeLeft", "15"
            );
        });

        GameSummaryResponse response = gameService.startGame("XK92TZ", "host-1");

        assertThat(response.roomCode()).isEqualTo("XK92TZ");
        assertThat(response.phase()).isEqualTo("PICKING");
        verify(gameRepository).save(any(Game.class));
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));
        verify(messagingTemplate).convertAndSendToUser(eq("host-1"), eq("/queue/word"), any(WordPromptMessage.class));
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

    @Test
    @DisplayName("startGame throws 400 Bad Request when fewer than 2 players exist")
    void testStartGameRequiresTwoPlayers() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries("room:XK92TZ")).thenReturn(Map.of(
                "hostGuestId", "host-1",
                "hostName", "Alice"
        ));
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "host-1", "Alice|#FF6B6B"
        ));

        assertThatThrownBy(() -> gameService.startGame("XK92TZ", "host-1"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("At least 2 players");
    }

    @Test
    @DisplayName("drawerPickedWord transitions to DRAWING, creates blanks, and delivers private word")
    void testDrawerPickedWordSuccess() {
        String gameId = UUID.randomUUID().toString();
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForList()).thenReturn(listOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);

        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "phase", "PICKING",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "1",
                "totalRounds", "3",
                "drawTime", "80"
        ));
        when(listOperations.range("game:" + gameId + ":choices", 0L, -1L)).thenReturn(List.of("pizza", "dragon", "robot"));

        gameService.drawerPickedWord(gameId, "drawer-1", "dragon");

        verify(valueOperations).set(eq("game:" + gameId + ":word"), eq("dragon"), any());
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));

        ArgumentCaptor<WordPromptMessage> wordCaptor = ArgumentCaptor.forClass(WordPromptMessage.class);
        verify(messagingTemplate).convertAndSendToUser(eq("drawer-1"), eq("/queue/word"), wordCaptor.capture());
        assertThat(wordCaptor.getValue().word()).isEqualTo("dragon");
    }

    @Test
    @DisplayName("submitGuess awards scaled points and broadcasts masked SUCCESS message on exact match")
    void testSubmitGuessCorrectMatch() {
        String gameId = UUID.randomUUID().toString();
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);

        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(gameId);
        when(valueOperations.get("game:" + gameId + ":word")).thenReturn("dragon");
        when(setOperations.isMember("game:" + gameId + ":guessed", "player-2")).thenReturn(false);
        when(setOperations.members("game:" + gameId + ":guessed")).thenReturn(Set.of("player-2"));

        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "phase", "DRAWING",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "1",
                "totalRounds", "3",
                "drawTime", "80",
                "timeLeft", "60",
                "wordLength", "6",
                "blanks", "_ _ _ _ _ _"
        ));
        // 3 players total -> 2 guessers required -> 1 guessed so round keeps going
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "drawer-1", "Alice|#FF6B6B",
                "player-2", "Bob|#4ECDC4",
                "player-3", "Charlie|#FED766"
        ));

        gameService.submitGuess("XK92TZ", "player-2", "Bob", "#4ECDC4", "DRAGON");

        // 200 + 800 * (60/80) = 800
        verify(setOperations).add("game:" + gameId + ":guessed", "player-2");
        verify(zSetOperations).incrementScore("game:" + gameId + ":scores", "player-2", 800.0);

        ArgumentCaptor<ChatMessageEvent> chatCaptor = ArgumentCaptor.forClass(ChatMessageEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/chat"), chatCaptor.capture());
        assertThat(chatCaptor.getValue().type()).isEqualTo("SUCCESS");
        assertThat(chatCaptor.getValue().pointsAwarded()).isEqualTo(800);
        assertThat(chatCaptor.getValue().text()).doesNotContain("dragon");
    }

    @Test
    @DisplayName("submitGuess sends private CLOSE alert when edit distance is 1")
    void testSubmitGuessCloseMatch() {
        String gameId = UUID.randomUUID().toString();
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);

        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(gameId);
        when(valueOperations.get("game:" + gameId + ":word")).thenReturn("dragon");
        when(setOperations.isMember("game:" + gameId + ":guessed", "player-2")).thenReturn(false);

        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "phase", "DRAWING",
                "drawerGuestId", "drawer-1"
        ));

        gameService.submitGuess("XK92TZ", "player-2", "Bob", "#4ECDC4", "drgon");

        ArgumentCaptor<ChatMessageEvent> privateCaptor = ArgumentCaptor.forClass(ChatMessageEvent.class);
        verify(messagingTemplate).convertAndSendToUser(eq("player-2"), eq("/queue/chat"), privateCaptor.capture());
        assertThat(privateCaptor.getValue().type()).isEqualTo("CLOSE");
        assertThat(privateCaptor.getValue().text()).contains("very close");
    }

    @Test
    @DisplayName("submitGuess rejects active drawer from guessing own word")
    void testSubmitGuessDrawerRejected() {
        String gameId = UUID.randomUUID().toString();
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(gameId);
        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "phase", "DRAWING",
                "drawerGuestId", "drawer-1"
        ));

        gameService.submitGuess("XK92TZ", "drawer-1", "Alice", "#FF6B6B", "dragon");

        verify(messagingTemplate).convertAndSendToUser(eq("drawer-1"), eq("/queue/errors"), any(SocketErrorMessage.class));
    }

    @Test
    @DisplayName("endRound awards drawer bonus, persists GameRound, and reveals word")
    void testEndRoundRevealsWordAndSavesRound() {
        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);

        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "phase", "DRAWING",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "1",
                "totalRounds", "3",
                "wordLength", "6",
                "blanks", "_ _ _ _ _ _"
        ));
        when(valueOperations.get("game:" + gameId + ":word")).thenReturn("dragon");
        when(setOperations.size("game:" + gameId + ":guessed")).thenReturn(2L);

        gameService.endRound(gameId);

        verify(zSetOperations).incrementScore("game:" + gameId + ":scores", "drawer-1", 200.0);
        verify(gameRoundRepository).save(any(GameRound.class));

        ArgumentCaptor<GameStateEvent> eventCaptor = ArgumentCaptor.forClass(GameStateEvent.class);
        verify(messagingTemplate, atLeastOnce()).convertAndSend(eq("/topic/room/XK92TZ/game-state"), eventCaptor.capture());
        assertThat(eventCaptor.getValue().phase()).isEqualTo("REVEAL");
        assertThat(eventCaptor.getValue().word()).isEqualTo("dragon");
    }

    @Test
    @DisplayName("endGame persists final GameScore list, updates Game status, and broadcasts GAME_OVER")
    void testEndGamePersistsScoresAndBroadcastsGameOver() {
        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        Game gameEntity = new Game(gameUuid, UUID.randomUUID(), "XK92TZ");

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);

        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "phase", "REVEAL",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "totalRounds", "3"
        ));
        when(valueOperations.get("game:" + gameId + ":word")).thenReturn("dragon");
        when(gameRepository.findById(gameUuid)).thenReturn(Optional.of(gameEntity));

        gameService.endGame(gameId);

        verify(gameRepository).save(gameEntity);
        assertThat(gameEntity.getStatus()).isEqualTo("FINISHED");

        ArgumentCaptor<GameStateEvent> eventCaptor = ArgumentCaptor.forClass(GameStateEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/game-state"), eventCaptor.capture());
        assertThat(eventCaptor.getValue().phase()).isEqualTo("GAME_OVER");
    }

    @Test
    @DisplayName("getDrawerWordPrompt rejects non-drawer with 403 Forbidden")
    void testGetDrawerWordPromptForbidden() {
        String gameId = UUID.randomUUID().toString();
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "drawerGuestId", "drawer-1",
                "phase", "DRAWING"
        ));

        assertThatThrownBy(() -> gameService.getDrawerWordPrompt(gameId, "guesser-2"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Only the active drawer");
    }

    @Test
    @DisplayName("handlePlayerLeft reassigns new drawer during PICKING when 2+ players remain")
    void testHandlePlayerLeftDrawerDuringPickingReassignsDrawer() {
        String gameId = UUID.randomUUID().toString();
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(redisTemplate.opsForList()).thenReturn(listOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);

        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(gameId);
        when(setOperations.isMember("game:" + gameId + ":departed", "drawer-1")).thenReturn(false);
        when(listOperations.range("game:" + gameId + ":turn-order", 0L, -1L)).thenReturn(List.of("player-2", "player-3"));
        when(wordClientService.fetchWords("Animals", 3)).thenReturn(List.of("otter", "panda", "koala"));

        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "id", gameId,
                "roomCode", "XK92TZ",
                "status", "IN_PROGRESS",
                "phase", "PICKING",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "1",
                "totalRounds", "3",
                "category", "Animals"
        ));
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "player-2", "Bob|#4ECDC4",
                "player-3", "Charlie|#FED766"
        ));

        gameService.handlePlayerLeft("XK92TZ", "drawer-1", "Alice");

        verify(listOperations).remove("game:" + gameId + ":turn-order", 0, "drawer-1");
        verify(redisTemplate).delete("game:" + gameId + ":choices");

        ArgumentCaptor<ChatMessageEvent> chatCaptor = ArgumentCaptor.forClass(ChatMessageEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/chat"), chatCaptor.capture());
        assertThat(chatCaptor.getValue().type()).isEqualTo("SYSTEM");
        assertThat(chatCaptor.getValue().text()).contains("Assigning a new drawer");

        ArgumentCaptor<GameStateEvent> stateCaptor = ArgumentCaptor.forClass(GameStateEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/game-state"), stateCaptor.capture());
        assertThat(stateCaptor.getValue().phase()).isEqualTo("PICKING");
        assertThat(stateCaptor.getValue().drawerGuestId()).isEqualTo("player-2");

        verify(messagingTemplate).convertAndSendToUser(eq("player-2"), eq("/queue/word"), any(WordPromptMessage.class));
    }

    @Test
    @DisplayName("handlePlayerLeft ends round early when drawer leaves during DRAWING with 2+ players left")
    void testHandlePlayerLeftDrawerDuringDrawingEndsRoundEarly() {
        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(redisTemplate.opsForList()).thenReturn(listOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);

        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(gameId);
        when(valueOperations.get("game:" + gameId + ":word")).thenReturn("diamond");
        when(setOperations.isMember("game:" + gameId + ":departed", "drawer-1")).thenReturn(false);
        when(setOperations.size("game:" + gameId + ":guessed")).thenReturn(0L);

        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "status", "IN_PROGRESS",
                "phase", "DRAWING",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "1",
                "totalRounds", "3",
                "wordLength", "7",
                "blanks", "_ _ _ _ _ _ _"
        ));
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "player-2", "Bob|#4ECDC4",
                "player-3", "Charlie|#FED766"
        ));

        gameService.handlePlayerLeft("XK92TZ", "drawer-1", "Alice");

        ArgumentCaptor<GameStateEvent> stateCaptor = ArgumentCaptor.forClass(GameStateEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/game-state"), stateCaptor.capture());
        assertThat(stateCaptor.getValue().phase()).isEqualTo("REVEAL");
        assertThat(stateCaptor.getValue().word()).isEqualTo("diamond");
    }

    @Test
    @DisplayName("handlePlayerLeft ends game when fewer than 2 players remain")
    void testHandlePlayerLeftEndsGameWhenTooFewPlayersRemain() {
        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        Game gameEntity = new Game(gameUuid, UUID.randomUUID(), "XK92TZ");

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(redisTemplate.opsForList()).thenReturn(listOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);

        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(gameId);
        when(setOperations.isMember("game:" + gameId + ":departed", "drawer-1")).thenReturn(false);
        when(gameRepository.findById(gameUuid)).thenReturn(Optional.of(gameEntity));
        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "status", "IN_PROGRESS",
                "phase", "PICKING",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "totalRounds", "3"
        ));
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "player-2", "Bob|#4ECDC4"
        ));

        gameService.handlePlayerLeft("XK92TZ", "drawer-1", "Alice");

        assertThat(gameEntity.getStatus()).isEqualTo("FINISHED");

        ArgumentCaptor<ChatMessageEvent> chatCaptor = ArgumentCaptor.forClass(ChatMessageEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/chat"), chatCaptor.capture());
        assertThat(chatCaptor.getValue().text()).contains("Not enough players to continue");

        ArgumentCaptor<GameStateEvent> stateCaptor = ArgumentCaptor.forClass(GameStateEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/game-state"), stateCaptor.capture());
        assertThat(stateCaptor.getValue().phase()).isEqualTo("GAME_OVER");
    }

    @Test
    @DisplayName("handlePlayerLeft ends round early when remaining guessers have all already guessed")
    void testHandlePlayerLeftGuesserTriggersEarlyRoundEnd() {
        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(redisTemplate.opsForList()).thenReturn(listOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);

        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(gameId);
        when(valueOperations.get("game:" + gameId + ":word")).thenReturn("dragon");
        when(setOperations.isMember("game:" + gameId + ":departed", "player-3")).thenReturn(false);
        // player-2 already guessed before player-3 left, leaving 2 players (drawer-1, player-2)
        when(setOperations.members("game:" + gameId + ":guessed")).thenReturn(Set.of("player-2"));

        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "status", "IN_PROGRESS",
                "phase", "DRAWING",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "1",
                "totalRounds", "3",
                "wordLength", "6",
                "blanks", "_ _ _ _ _ _"
        ));
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "drawer-1", "Alice|#FF6B6B",
                "player-2", "Bob|#4ECDC4"
        ));

        gameService.handlePlayerLeft("XK92TZ", "player-3", "Charlie");

        ArgumentCaptor<GameStateEvent> stateCaptor = ArgumentCaptor.forClass(GameStateEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/game-state"), stateCaptor.capture());
        assertThat(stateCaptor.getValue().phase()).isEqualTo("REVEAL");
    }

    @Test
    @DisplayName("handlePlayerLeft does nothing when player already reconnected")
    void testHandlePlayerLeftSkipsWhenReconnected() {
        String gameId = UUID.randomUUID().toString();
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);

        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(gameId);
        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "status", "IN_PROGRESS",
                "phase", "PICKING",
                "drawerGuestId", "drawer-1"
        ));
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "drawer-1", "Alice|#FF6B6B",
                "player-2", "Bob|#4ECDC4"
        ));

        gameService.handlePlayerLeft("XK92TZ", "drawer-1", "Alice");

        verify(messagingTemplate, never()).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));
    }

    @Test
    @DisplayName("onPlayerConnected cancels pending onPlayerDisconnected grace check")
    void testOnPlayerDisconnectedCancelledByReconnect() throws InterruptedException {
        GameService fastGraceService = new GameService(
                redisTemplate, messagingTemplate, wordClientService, drawingService,
                presenceService, gameRepository, gameRoundRepository, gameScoreRepository, 80L
        );
        try {
            String gameId = UUID.randomUUID().toString();
            when(redisTemplate.opsForValue()).thenReturn(valueOperations);
            when(redisTemplate.opsForSet()).thenReturn(setOperations);
            when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(gameId);

            fastGraceService.onPlayerDisconnected("XK92TZ", "drawer-1", "Alice");
            fastGraceService.onPlayerConnected("XK92TZ", "drawer-1");

            Thread.sleep(150L);

            verify(hashOperations, never()).entries("game:" + gameId + ":state");
        } finally {
            fastGraceService.shutdownScheduler();
        }
    }

    @Test
    @DisplayName("startGame rejects unready players and rejects duplicate IN_PROGRESS start")
    void testStartGameRejectsUnreadyAndDuplicate() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        when(hashOperations.entries("room:XK92TZ")).thenReturn(Map.of(
                "hostGuestId", "host-1",
                "status", "WAITING"
        ));
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "host-1", "Alice|#FF6B6B",
                "player-2", "Bob|#4ECDC4"
        ));
        when(hashOperations.entries("room:XK92TZ:ready")).thenReturn(Map.of());

        assertThatThrownBy(() -> gameService.startGame("XK92TZ", "host-1"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("ready");

        when(hashOperations.entries("room:XK92TZ")).thenReturn(Map.of(
                "hostGuestId", "host-1",
                "status", "IN_PROGRESS"
        ));
        assertThatThrownBy(() -> gameService.startGame("XK92TZ", "host-1"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("already in progress");
    }

    @Test
    @DisplayName("endRound DB save failure prevents bonus doubling on retry")
    void testEndRoundFailureDoesNotDoubleBonus() {
        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);

        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "phase", "DRAWING",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "1",
                "totalRounds", "3",
                "wordLength", "6",
                "blanks", "_ _ _ _ _ _"
        ));
        when(valueOperations.get("game:" + gameId + ":word")).thenReturn("dragon");
        when(setOperations.size("game:" + gameId + ":guessed")).thenReturn(1L);

        doThrow(new RuntimeException("DB offline"))
                .doAnswer(invocation -> invocation.getArgument(0))
                .when(gameRoundRepository).save(any(GameRound.class));

        assertThatThrownBy(() -> gameService.endRound(gameId))
                .isInstanceOf(RuntimeException.class);
        verify(zSetOperations, never()).incrementScore(anyString(), anyString(), anyDouble());

        gameService.endRound(gameId);
        verify(zSetOperations, times(1)).incrementScore("game:" + gameId + ":scores", "drawer-1", 100.0);
    }

    @Test
    @DisplayName("endGame broadcasts actual currentRound on early finish")
    void testEndGameBroadcastsActualCurrentRound() {
        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        Game gameEntity = new Game(gameUuid, UUID.randomUUID(), "XK92TZ");

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "phase", "PICKING",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "1",
                "totalRounds", "5"
        ));
        when(gameRepository.findById(gameUuid)).thenReturn(Optional.of(gameEntity));

        gameService.endGame(gameId);

        ArgumentCaptor<GameStateEvent> eventCaptor = ArgumentCaptor.forClass(GameStateEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/game-state"), eventCaptor.capture());
        assertThat(eventCaptor.getValue().currentRound()).isEqualTo(1);
        assertThat(eventCaptor.getValue().totalRounds()).isEqualTo(5);
    }

    @Test
    @DisplayName("getGame and getScores fall back to PostgreSQL when Redis expires")
    void testGetGameAndScoresFallbackToPostgres() {
        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        Game persistedGame = new Game(gameUuid, UUID.randomUUID(), "XK92TZ");
        persistedGame.setStatus("FINISHED");
        GameRound round = new GameRound(gameUuid, 2, "drawer-1", "Al|Ice", "castle",
                java.time.LocalDateTime.now().minusMinutes(1), java.time.LocalDateTime.now());
        GameScore score = new GameScore(gameUuid, "player-2", "Al|Ice", "#123456", 900, 1);

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of());
        when(gameRepository.findById(gameUuid)).thenReturn(Optional.of(persistedGame));
        when(gameRoundRepository.findByGameIdOrderByRoundNumberAsc(gameUuid)).thenReturn(List.of(round));
        when(gameScoreRepository.findByGameIdOrderByScoreDesc(gameUuid)).thenReturn(List.of(score));

        GameSummaryResponse summary = gameService.getGame(gameId);

        assertThat(summary.phase()).isEqualTo("GAME_OVER");
        assertThat(summary.word()).isEqualTo("castle");
        assertThat(summary.currentRound()).isEqualTo(2);
        assertThat(summary.scores()).hasSize(1);
        assertThat(summary.scores().get(0).name()).isEqualTo("Al|Ice");
        assertThat(summary.scores().get(0).color()).isEqualTo("#123456");
    }

    @Test
    @DisplayName("does not end round early when disconnected guesser is in grace period and connected guesser remains")
    void testDoesNotEndRoundWhileConnectedGuesserStillPlaying() {
        String gameId = UUID.randomUUID().toString();
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);

        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(gameId);
        when(valueOperations.get("game:" + gameId + ":word")).thenReturn("dragon");
        when(setOperations.isMember("game:" + gameId + ":guessed", "player-3")).thenReturn(false);
        // player-2 already guessed before disconnecting, player-3 just guessed, player-4 still active & hasn't guessed
        when(setOperations.members("game:" + gameId + ":guessed")).thenReturn(Set.of("player-2", "player-3"));

        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "phase", "DRAWING",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "1",
                "totalRounds", "3",
                "drawTime", "80",
                "timeLeft", "60",
                "wordLength", "6",
                "blanks", "_ _ _ _ _ _"
        ));
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "drawer-1", "Alice|#FF6B6B",
                "player-3", "Charlie|#FED766",
                "player-4", "Dana|#00BBF9"
        ));

        gameService.submitGuess("XK92TZ", "player-3", "Charlie", "#FED766", "dragon");

        verify(messagingTemplate, never()).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));
    }

    @Test
    @DisplayName("onPlayerConnected restores rejoining player to turn-order without clearing guessed status")
    void testOnPlayerConnectedRestoresTurnOrder() {
        String gameId = UUID.randomUUID().toString();
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(redisTemplate.opsForList()).thenReturn(listOperations);

        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(gameId);
        when(listOperations.range("game:" + gameId + ":turn-order", 0L, -1L)).thenReturn(List.of("drawer-1", "player-3"));

        gameService.onPlayerConnected("XK92TZ", "player-2");

        verify(setOperations).remove("game:" + gameId + ":departed", "player-2");
        verify(listOperations).rightPush("game:" + gameId + ":turn-order", "player-2");
        verify(setOperations, never()).remove("game:" + gameId + ":guessed", "player-2");
    }

    @Test
    @DisplayName("getGame preserves word, drawer, and totalRounds after full Redis expiry on early finish")
    void testGetGameEarlyFinishFallbackPreservesWordDrawerAndTotalRounds() {
        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        Game persistedGame = new Game(gameUuid, UUID.randomUUID(), "XK92TZ");
        persistedGame.setStatus("FINISHED");
        persistedGame.setCurrentRound(1);
        persistedGame.setTotalRounds(3);
        persistedGame.setDrawerGuestId("drawer-1");
        persistedGame.setDrawerName("Alice");
        persistedGame.setFinalWord("lantern");

        GameScore s1 = new GameScore(gameUuid, "drawer-1", "Alice", "#FF6B6B", 0, 0);
        GameScore s2 = new GameScore(gameUuid, "player-2", "Bob", "#4ECDC4", 500, 1);

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of());
        when(gameRepository.findById(gameUuid)).thenReturn(Optional.of(persistedGame));
        when(gameRoundRepository.findByGameIdOrderByRoundNumberAsc(gameUuid)).thenReturn(List.of());
        when(gameScoreRepository.findByGameIdOrderByScoreDesc(gameUuid)).thenReturn(List.of(s2, s1));

        GameSummaryResponse summary = gameService.getGame(gameId);

        assertThat(summary.phase()).isEqualTo("GAME_OVER");
        assertThat(summary.currentRound()).isEqualTo(1);
        assertThat(summary.totalRounds()).isEqualTo(3);
        assertThat(summary.drawerGuestId()).isEqualTo("drawer-1");
        assertThat(summary.drawerName()).isEqualTo("Alice");
        assertThat(summary.word()).isEqualTo("lantern");
        assertThat(summary.scores()).hasSize(2);
        assertThat(summary.rounds()).isEmpty();
    }

    @Test
    @DisplayName("getGame returns round-by-round breakdown with revealed words")
    void testGetGameIncludesRoundBreakdown() {
        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        GameRound round1 = new GameRound(gameUuid, 1, "drawer-1", "Alice", "lantern",
                java.time.LocalDateTime.now().minusMinutes(2), java.time.LocalDateTime.now().minusMinutes(1));
        GameRound round2 = new GameRound(gameUuid, 2, "player-2", "Bob", "dragon",
                java.time.LocalDateTime.now().minusMinutes(1), java.time.LocalDateTime.now());

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "id", gameId,
                "roomCode", "XK92TZ",
                "status", "FINISHED",
                "phase", "GAME_OVER",
                "drawerGuestId", "player-2",
                "drawerName", "Bob",
                "currentRound", "2",
                "totalRounds", "2",
                "lastWord", "dragon"
        ));
        when(gameRoundRepository.findByGameIdOrderByRoundNumberAsc(gameUuid)).thenReturn(List.of(round1, round2));

        GameSummaryResponse summary = gameService.getGame(gameId);

        assertThat(summary.rounds()).hasSize(2);
        assertThat(summary.rounds().get(0).drawerName()).isEqualTo("Alice");
        assertThat(summary.rounds().get(0).word()).isEqualTo("lantern");
        assertThat(summary.rounds().get(1).drawerName()).isEqualTo("Bob");
        assertThat(summary.rounds().get(1).word()).isEqualTo("dragon");
    }

    @Test
    @DisplayName("endGame DB failure leaves state retryable and second retry finishes cleanly")
    void testEndGameFailureRetriesCleanly() {
        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        Game gameEntity = new Game(gameUuid, UUID.randomUUID(), "XK92TZ");

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "status", "IN_PROGRESS",
                "phase", "REVEAL",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "3",
                "totalRounds", "3"
        ));
        when(hashOperations.get("game:" + gameId + ":state", "roomCode")).thenReturn("XK92TZ");
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of("drawer-1", "Alice|#FF6B6B"));
        var tuple = org.springframework.data.redis.core.ZSetOperations.TypedTuple.of("drawer-1", 100.0);
        when(zSetOperations.reverseRangeWithScores("game:" + gameId + ":scores", 0, -1)).thenReturn(Set.of(tuple));
        when(gameRepository.findById(gameUuid)).thenReturn(Optional.of(gameEntity));

        doThrow(new RuntimeException("Transient DB error"))
                .doAnswer(invocation -> invocation.getArgument(0))
                .when(gameScoreRepository).saveAll(anyList());

        assertThatThrownBy(() -> gameService.endGame(gameId))
                .isInstanceOf(RuntimeException.class);
        verify(messagingTemplate, never()).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));

        gameService.endGame(gameId);
        verify(gameScoreRepository, times(2)).saveAll(anyList());
        verify(redisTemplate).execute(
                eq(GameService.RECORD_LEADERBOARD_SCRIPT),
                eq(List.of("game:" + gameId + ":leaderboard-recorded", "leaderboard:alltime", "leaderboard:names")),
                eq("drawer-1"),
                eq("100"),
                eq("Alice"),
                anyString()
        );
        verify(redisTemplate).delete("room:XK92TZ:ready");
        verify(presenceService).broadcastPlayers("XK92TZ");
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));
        assertThat(gameEntity.getStatus()).isEqualTo("FINISHED");
    }

    @Test
    @DisplayName("endGame executes atomic Lua leaderboard script and retries cleanly on Redis timeout without freezing")
    void testEndGameLeaderboardFailureRetriesIdempotently() {
        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        Game gameEntity = new Game(gameUuid, UUID.randomUUID(), "XK92TZ");

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);

        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "status", "IN_PROGRESS",
                "phase", "REVEAL",
                "drawerGuestId", "guest-a",
                "drawerName", "Robin",
                "currentRound", "3",
                "totalRounds", "3"
        ));
        when(hashOperations.get("game:" + gameId + ":state", "roomCode")).thenReturn("XK92TZ");
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of(
                "guest-a", "Robin|#FF6B6B",
                "guest-b", "Robin|#4ECDC4"
        ));
        Set<org.springframework.data.redis.core.ZSetOperations.TypedTuple<String>> scores = new java.util.LinkedHashSet<>();
        scores.add(org.springframework.data.redis.core.ZSetOperations.TypedTuple.of("guest-a", 1000.0));
        scores.add(org.springframework.data.redis.core.ZSetOperations.TypedTuple.of("guest-b", 100.0));
        when(zSetOperations.reverseRangeWithScores("game:" + gameId + ":scores", 0, -1)).thenReturn(scores);
        when(gameRepository.findById(gameUuid)).thenReturn(Optional.of(gameEntity));

        List<String> keys = List.of("game:" + gameId + ":leaderboard-recorded", "leaderboard:alltime", "leaderboard:names");
        org.mockito.Mockito.lenient()
                .when(redisTemplate.execute(eq(GameService.RECORD_LEADERBOARD_SCRIPT), eq(keys),
                        eq("guest-a"), eq("1000"), eq("Robin"), anyString()))
                .thenReturn(1L, 0L);
        doThrow(new RuntimeException("Redis timeout on guest-b"))
                .doReturn(1L)
                .when(redisTemplate).execute(eq(GameService.RECORD_LEADERBOARD_SCRIPT), eq(keys),
                        eq("guest-b"), eq("100"), eq("Robin"), anyString());

        assertThatThrownBy(() -> gameService.endGame(gameId))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Redis timeout");
        verify(messagingTemplate, never()).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));
        verify(redisTemplate, never()).delete("room:XK92TZ:ready");

        // Retry completes atomically (guest-a script returns 0 because SISMEMBER == 1, guest-b commits) and broadcasts GAME_OVER
        gameService.endGame(gameId);
        verify(redisTemplate).delete("room:XK92TZ:ready");
        verify(presenceService).broadcastPlayers("XK92TZ");
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));
        assertThat(GameService.RECORD_LEADERBOARD_SCRIPT.getScriptAsString())
                .contains("SISMEMBER")
                .contains("HSET")
                .contains("ZINCRBY")
                .contains("SADD");
    }

    @Test
    @DisplayName("drawerPickedWord initializes PowerUpService round state and endRound clears it")
    void testPowerUpServiceLifecycleIntegration() {
        PowerUpService powerUpService = org.mockito.Mockito.mock(PowerUpService.class);
        GameService wiredService = new GameService(
                redisTemplate, messagingTemplate, wordClientService, drawingService,
                presenceService, gameRepository, gameRoundRepository, gameScoreRepository,
                null, powerUpService, 4500L
        );

        String gameId = UUID.randomUUID().toString();
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForList()).thenReturn(listOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);

        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "phase", "PICKING",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "1",
                "totalRounds", "3",
                "drawTime", "80"
        ));
        when(listOperations.range("game:" + gameId + ":choices", 0L, -1L)).thenReturn(List.of("pizza", "dragon", "robot"));

        wiredService.drawerPickedWord(gameId, "drawer-1", "dragon");
        verify(powerUpService).initializeRoundPowerUps(gameId, "XK92TZ", "drawer-1", 80);

        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(setOperations.size("game:" + gameId + ":guessed")).thenReturn(1L);
        when(valueOperations.get("game:" + gameId + ":word")).thenReturn("dragon");
        when(hashOperations.entries("game:" + gameId + ":state")).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "phase", "DRAWING",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "1",
                "totalRounds", "3",
                "wordLength", "6",
                "blanks", "_ _ _ _ _ _"
        ));

        wiredService.endRound(gameId);
        wiredService.shutdownScheduler();
        verify(powerUpService).clearRoundPowerUps(gameId, "XK92TZ");
    }

    @Test
    @DisplayName("endGame ready-reset failure keeps state in REVEAL so retry clears readiness and broadcasts GAME_OVER")
    void testEndGameReadyResetFailureRetriesCleanly() {
        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        String gameKey = "game:" + gameId + ":state";
        Game gameEntity = new Game(gameUuid, UUID.randomUUID(), "XK92TZ");

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(hashOperations.entries(gameKey)).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "status", "IN_PROGRESS",
                "phase", "REVEAL",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "3",
                "totalRounds", "3"
        ));
        when(hashOperations.get(gameKey, "roomCode")).thenReturn("XK92TZ");
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of("drawer-1", "Alice|#FF6B6B"));
        var tuple = org.springframework.data.redis.core.ZSetOperations.TypedTuple.of("drawer-1", 100.0);
        when(zSetOperations.reverseRangeWithScores("game:" + gameId + ":scores", 0, -1)).thenReturn(Set.of(tuple));
        when(gameRepository.findById(gameUuid)).thenReturn(Optional.of(gameEntity));

        List<String> keys = List.of("game:" + gameId + ":leaderboard-recorded", "leaderboard:alltime", "leaderboard:names");
        when(redisTemplate.execute(eq(GameService.RECORD_LEADERBOARD_SCRIPT), eq(keys),
                eq("drawer-1"), eq("100"), eq("Alice"), anyString()))
                .thenReturn(1L, 0L);
        doThrow(new RuntimeException("Simulated Redis failure before ready reset"))
                .doReturn(true)
                .when(redisTemplate).delete("room:XK92TZ:ready");

        assertThatThrownBy(() -> gameService.endGame(gameId))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("ready reset");
        verify(hashOperations, never()).put("room:XK92TZ", "status", "FINISHED");
        verify(hashOperations, never()).putAll(eq(gameKey), anyMap());
        verify(presenceService, never()).broadcastPlayers("XK92TZ");
        verify(messagingTemplate, never()).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));

        gameService.endGame(gameId);
        var order = org.mockito.Mockito.inOrder(redisTemplate, hashOperations, presenceService, messagingTemplate);
        order.verify(redisTemplate, times(2)).delete("room:XK92TZ:ready");
        order.verify(hashOperations).put("room:XK92TZ", "status", "FINISHED");
        order.verify(presenceService).broadcastPlayers("XK92TZ");
        order.verify(hashOperations).putAll(eq(gameKey), anyMap());
        order.verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));
    }

    @Test
    @DisplayName("endGame player-list broadcast failure keeps state in REVEAL so retry finishes with GAME_OVER")
    void testEndGamePlayerBroadcastFailureRetriesCleanly() {
        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        String gameKey = "game:" + gameId + ":state";
        Game gameEntity = new Game(gameUuid, UUID.randomUUID(), "XK92TZ");

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(hashOperations.entries(gameKey)).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "status", "IN_PROGRESS",
                "phase", "REVEAL",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "3",
                "totalRounds", "3"
        ));
        when(hashOperations.get(gameKey, "roomCode")).thenReturn("XK92TZ");
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of("drawer-1", "Alice|#FF6B6B"));
        var tuple = org.springframework.data.redis.core.ZSetOperations.TypedTuple.of("drawer-1", 100.0);
        when(zSetOperations.reverseRangeWithScores("game:" + gameId + ":scores", 0, -1)).thenReturn(Set.of(tuple));
        when(gameRepository.findById(gameUuid)).thenReturn(Optional.of(gameEntity));

        List<String> keys = List.of("game:" + gameId + ":leaderboard-recorded", "leaderboard:alltime", "leaderboard:names");
        when(redisTemplate.execute(eq(GameService.RECORD_LEADERBOARD_SCRIPT), eq(keys),
                eq("drawer-1"), eq("100"), eq("Alice"), anyString()))
                .thenReturn(1L, 0L);
        doThrow(new RuntimeException("Simulated Redis failure during final player refresh"))
                .doNothing()
                .when(presenceService).broadcastPlayers("XK92TZ");

        assertThatThrownBy(() -> gameService.endGame(gameId))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("player refresh");
        verify(hashOperations, never()).putAll(eq(gameKey), anyMap());
        verify(messagingTemplate, never()).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));

        gameService.endGame(gameId);
        verify(presenceService, times(2)).broadcastPlayers("XK92TZ");
        verify(hashOperations).putAll(eq(gameKey), anyMap());
        verify(messagingTemplate).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));
    }

    @Test
    @DisplayName("endGame recovers room sync and GAME_OVER broadcast when GAME_OVER Redis write loses its reply")
    void testEndGameLostAckOnGameOverWriteRecoversNotification() {
        RoomClientService roomClientService = org.mockito.Mockito.mock(RoomClientService.class);
        GameService wiredService = new GameService(
                redisTemplate, messagingTemplate, wordClientService, drawingService,
                presenceService, gameRepository, gameRoundRepository, gameScoreRepository,
                roomClientService, null, 4500L
        );

        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        String gameKey = "game:" + gameId + ":state";
        Game gameEntity = new Game(gameUuid, UUID.randomUUID(), "XK92TZ");

        Map<Object, Object> activeState = Map.of(
                "roomCode", "XK92TZ",
                "status", "IN_PROGRESS",
                "phase", "REVEAL",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "3",
                "totalRounds", "3"
        );
        Map<Object, Object> persistedGameOverPendingAck = Map.of(
                "roomCode", "XK92TZ",
                "status", "FINISHED",
                "phase", "GAME_OVER",
                "gameOverSent", "false",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "3",
                "totalRounds", "3",
                "lastWord", "moon"
        );

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(hashOperations.entries(gameKey)).thenReturn(activeState, persistedGameOverPendingAck);
        when(hashOperations.get(gameKey, "roomCode")).thenReturn("XK92TZ");
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of("drawer-1", "Alice|#FF6B6B"));
        var tuple = org.springframework.data.redis.core.ZSetOperations.TypedTuple.of("drawer-1", 100.0);
        when(zSetOperations.reverseRangeWithScores("game:" + gameId + ":scores", 0, -1)).thenReturn(Set.of(tuple));
        when(gameRepository.findById(gameUuid)).thenReturn(Optional.of(gameEntity));

        List<String> keys = List.of("game:" + gameId + ":leaderboard-recorded", "leaderboard:alltime", "leaderboard:names");
        when(redisTemplate.execute(eq(GameService.RECORD_LEADERBOARD_SCRIPT), eq(keys),
                eq("drawer-1"), eq("100"), eq("Alice"), anyString()))
                .thenReturn(1L);
        doThrow(new RuntimeException("Simulated lost Redis reply after applying GAME_OVER"))
                .when(hashOperations).putAll(eq(gameKey), anyMap());

        // First call applies GAME_OVER/gameOverSent=false in Redis, then throws before sync/broadcast
        assertThatThrownBy(() -> wiredService.endGame(gameId))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("lost Redis reply");
        verify(roomClientService, never()).updateRoomStatus("XK92TZ", "FINISHED");
        verify(messagingTemplate, never()).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));

        // Retry sees GAME_OVER + gameOverSent=false and completes notifications without re-saving scores or resetting ready again
        wiredService.endGame(gameId);
        verify(gameScoreRepository, times(1)).saveAll(anyList());
        verify(redisTemplate, times(1)).delete("room:XK92TZ:ready");
        verify(presenceService, times(1)).broadcastPlayers("XK92TZ");
        verify(roomClientService, times(1)).updateRoomStatus("XK92TZ", "FINISHED");
        verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));
        verify(hashOperations).put(gameKey, "gameOverSent", "true");
        wiredService.shutdownScheduler();
    }

    @Test
    @DisplayName("handlePlayerLeft retries endGame when <2 players remain even after player is marked departed")
    void testHandlePlayerLeftRetryEndsGameWithoutDuplicateChat() {
        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        String gameKey = "game:" + gameId + ":state";
        Game gameEntity = new Game(gameUuid, UUID.randomUUID(), "XK92TZ");

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(gameId);
        when(hashOperations.entries(gameKey)).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "status", "IN_PROGRESS",
                "phase", "PICKING",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "1",
                "totalRounds", "3"
        ));
        when(hashOperations.get(gameKey, "roomCode")).thenReturn("XK92TZ");
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of("player-2", "Bob|#4ECDC4"));
        when(hashOperations.entries("game:" + gameId + ":player-meta")).thenReturn(Map.of("drawer-1", "Alice|#FF6B6B"));
        when(setOperations.isMember("game:" + gameId + ":departed", "drawer-1")).thenReturn(false, true);
        var tuple = org.springframework.data.redis.core.ZSetOperations.TypedTuple.of("drawer-1", 100.0);
        when(zSetOperations.reverseRangeWithScores("game:" + gameId + ":scores", 0, -1)).thenReturn(Set.of(tuple));
        when(gameRepository.findById(gameUuid)).thenReturn(Optional.of(gameEntity));

        List<String> keys = List.of("game:" + gameId + ":leaderboard-recorded", "leaderboard:alltime", "leaderboard:names");
        when(redisTemplate.execute(eq(GameService.RECORD_LEADERBOARD_SCRIPT), eq(keys),
                eq("drawer-1"), eq("100"), eq("Alice"), anyString()))
                .thenReturn(1L, 0L);
        doThrow(new RuntimeException("Simulated Redis failure before ready reset"))
                .doReturn(true)
                .when(redisTemplate).delete("room:XK92TZ:ready");

        assertThatThrownBy(() -> gameService.handlePlayerLeft("XK92TZ", "drawer-1", "Alice"))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("ready reset");
        verify(messagingTemplate, never()).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));

        gameService.handlePlayerLeft("XK92TZ", "drawer-1", "Alice");
        verify(setOperations, times(1)).add("game:" + gameId + ":departed", "drawer-1");
        verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/room/XK92TZ/chat"), any(ChatMessageEvent.class));
        verify(redisTemplate, times(2)).delete("room:XK92TZ:ready");
        verify(presenceService, times(1)).broadcastPlayers("XK92TZ");
        verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));
        verify(hashOperations).put(gameKey, "gameOverSent", "true");
    }

    @Test
    @DisplayName("stale GAME_OVER retry skips room-sync and broadcast once a rematch replaces room gameId")
    void testStaleGameOverRetryDoesNotOverwriteActiveRematch() {
        RoomClientService roomClientService = org.mockito.Mockito.mock(RoomClientService.class);
        GameService wiredService = new GameService(
                redisTemplate, messagingTemplate, wordClientService, drawingService,
                presenceService, gameRepository, gameRoundRepository, gameScoreRepository,
                roomClientService, null, 4500L
        );

        String oldGameId = UUID.randomUUID().toString();
        String newGameId = UUID.randomUUID().toString();
        String oldGameKey = "game:" + oldGameId + ":state";

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(hashOperations.entries(oldGameKey)).thenReturn(Map.of(
                "roomCode", "XK92TZ",
                "status", "FINISHED",
                "phase", "GAME_OVER",
                "gameOverSent", "false",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "1",
                "totalRounds", "1",
                "lastWord", "moon"
        ));
        when(valueOperations.get("game:" + oldGameId + ":word")).thenReturn("moon");
        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(newGameId);
        when(zSetOperations.reverseRangeWithScores("game:" + oldGameId + ":scores", 0, -1)).thenReturn(Set.of());

        wiredService.endGame(oldGameId);

        verify(roomClientService, never()).updateRoomStatus(anyString(), anyString());
        verify(messagingTemplate, never()).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));
        verify(hashOperations).put(oldGameKey, "gameOverSent", "true");
        wiredService.shutdownScheduler();
    }

    @Test
    @DisplayName("startRound with fewer than 2 players retries lost GAME_OVER ack via endGame and keeps prior timer on failure")
    void testStartRoundBetweenRoundsLostAckRecoversNotification() {
        RoomClientService roomClientService = org.mockito.Mockito.mock(RoomClientService.class);
        GameService wiredService = new GameService(
                redisTemplate, messagingTemplate, wordClientService, drawingService,
                presenceService, gameRepository, gameRoundRepository, gameScoreRepository,
                roomClientService, null, 4500L
        );

        UUID gameUuid = UUID.randomUUID();
        String gameId = gameUuid.toString();
        String gameKey = "game:" + gameId + ":state";
        Game gameEntity = new Game(gameUuid, UUID.randomUUID(), "XK92TZ");

        Map<Object, Object> revealState = Map.of(
                "roomCode", "XK92TZ",
                "status", "IN_PROGRESS",
                "phase", "REVEAL",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "1",
                "totalRounds", "3"
        );
        Map<Object, Object> gameOverPendingAck = Map.of(
                "roomCode", "XK92TZ",
                "status", "FINISHED",
                "phase", "GAME_OVER",
                "gameOverSent", "false",
                "drawerGuestId", "drawer-1",
                "drawerName", "Alice",
                "currentRound", "1",
                "totalRounds", "3",
                "lastWord", "moon"
        );

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(hashOperations.entries(gameKey)).thenReturn(revealState, revealState, gameOverPendingAck);
        when(hashOperations.entries("room:XK92TZ:players")).thenReturn(Map.of("drawer-1", "Alice|#FF6B6B"));
        when(hashOperations.get(gameKey, "roomCode")).thenReturn("XK92TZ");
        when(valueOperations.get("game:" + gameId + ":word")).thenReturn("moon");
        when(valueOperations.get("room:XK92TZ:gameId")).thenReturn(gameId);
        when(zSetOperations.reverseRangeWithScores("game:" + gameId + ":scores", 0, -1)).thenReturn(Set.of());
        when(gameRepository.findById(gameUuid)).thenReturn(Optional.of(gameEntity));
        doThrow(new RuntimeException("Simulated lost Redis reply after applying GAME_OVER"))
                .when(hashOperations).putAll(eq(gameKey), anyMap());

        // First call from between-round transition triggers endGame and throws after GAME_OVER write
        assertThatThrownBy(() -> wiredService.startRound(gameId, 2))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("lost Redis reply");
        verify(roomClientService, never()).updateRoomStatus("XK92TZ", "FINISHED");
        verify(messagingTemplate, never()).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));

        // Subsequent tick detects GAME_OVER + gameOverSent=false and completes room sync + broadcast
        wiredService.endGame(gameId);
        verify(roomClientService, times(1)).updateRoomStatus("XK92TZ", "FINISHED");
        verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/room/XK92TZ/game-state"), any(GameStateEvent.class));
        verify(hashOperations).put(gameKey, "gameOverSent", "true");
        wiredService.shutdownScheduler();
    }
}
