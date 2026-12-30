package com.skribblepro.game.service;

import com.skribblepro.dto.GameStateEvent;
import com.skribblepro.dto.game.ChatMessageEvent;
import com.skribblepro.dto.game.GameRoundSummaryDto;
import com.skribblepro.dto.game.GameSummaryResponse;
import com.skribblepro.dto.game.PlayerScoreDto;
import com.skribblepro.dto.game.SocketErrorMessage;
import com.skribblepro.dto.game.WordPromptMessage;
import com.skribblepro.game.model.Game;
import com.skribblepro.game.model.GameRound;
import com.skribblepro.game.model.GameScore;
import com.skribblepro.game.repository.GameRepository;
import com.skribblepro.game.repository.GameRoundRepository;
import com.skribblepro.game.repository.GameScoreRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class GameService {

    private static final Logger log = LoggerFactory.getLogger(GameService.class);
    private static final Duration GAME_TTL = Duration.ofHours(4);
    private static final int PICKING_SECONDS = 15;
    private static final int REVEAL_SECONDS = 5;
    private static final int DEFAULT_DRAW_SECONDS = 80;
    private static final long DEFAULT_RECONNECT_GRACE_MS = 4500L;
    static final DefaultRedisScript<Long> RECORD_LEADERBOARD_SCRIPT = createLeaderboardScript();

    private static DefaultRedisScript<Long> createLeaderboardScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setResultType(Long.class);
        script.setScriptText("""
                if redis.call('SISMEMBER', KEYS[1], ARGV[1]) == 1 then
                    return 0
                end
                redis.call('HSET', KEYS[3], ARGV[1], ARGV[3])
                redis.call('ZINCRBY', KEYS[2], tonumber(ARGV[2]), ARGV[1])
                redis.call('SADD', KEYS[1], ARGV[1])
                redis.call('EXPIRE', KEYS[1], tonumber(ARGV[4]))
                return 1
                """);
        return script;
    }

    private final StringRedisTemplate redisTemplate;
    private final SimpMessagingTemplate messagingTemplate;
    private final WordClientService wordClientService;
    private final DrawingService drawingService;
    private final PresenceService presenceService;
    private final GameRepository gameRepository;
    private final GameRoundRepository gameRoundRepository;
    private final GameScoreRepository gameScoreRepository;
    private final RoomClientService roomClientService;
    private final PowerUpService powerUpService;
    private final long reconnectGraceMs;

    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(4);
    private final ConcurrentHashMap<String, ScheduledFuture<?>> activeTimers = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ScheduledFuture<?>> pendingDisconnects = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Object> gameLocks = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Object> roomStartLocks = new ConcurrentHashMap<>();

    public GameService(StringRedisTemplate redisTemplate,
                       SimpMessagingTemplate messagingTemplate,
                       WordClientService wordClientService,
                       DrawingService drawingService,
                       PresenceService presenceService,
                       GameRepository gameRepository,
                       GameRoundRepository gameRoundRepository,
                       GameScoreRepository gameScoreRepository) {
        this(redisTemplate, messagingTemplate, wordClientService, drawingService, presenceService,
                gameRepository, gameRoundRepository, gameScoreRepository, null, DEFAULT_RECONNECT_GRACE_MS);
    }

    GameService(StringRedisTemplate redisTemplate,
                SimpMessagingTemplate messagingTemplate,
                WordClientService wordClientService,
                DrawingService drawingService,
                PresenceService presenceService,
                GameRepository gameRepository,
                GameRoundRepository gameRoundRepository,
                GameScoreRepository gameScoreRepository,
                long reconnectGraceMs) {
        this(redisTemplate, messagingTemplate, wordClientService, drawingService, presenceService,
                gameRepository, gameRoundRepository, gameScoreRepository, null, reconnectGraceMs);
    }

    public GameService(StringRedisTemplate redisTemplate,
                       SimpMessagingTemplate messagingTemplate,
                       WordClientService wordClientService,
                       DrawingService drawingService,
                       PresenceService presenceService,
                       GameRepository gameRepository,
                       GameRoundRepository gameRoundRepository,
                       GameScoreRepository gameScoreRepository,
                       RoomClientService roomClientService) {
        this(redisTemplate, messagingTemplate, wordClientService, drawingService, presenceService,
                gameRepository, gameRoundRepository, gameScoreRepository, roomClientService, null, DEFAULT_RECONNECT_GRACE_MS);
    }

    @Autowired
    public GameService(StringRedisTemplate redisTemplate,
                       SimpMessagingTemplate messagingTemplate,
                       WordClientService wordClientService,
                       DrawingService drawingService,
                       PresenceService presenceService,
                       GameRepository gameRepository,
                       GameRoundRepository gameRoundRepository,
                       GameScoreRepository gameScoreRepository,
                       RoomClientService roomClientService,
                       PowerUpService powerUpService) {
        this(redisTemplate, messagingTemplate, wordClientService, drawingService, presenceService,
                gameRepository, gameRoundRepository, gameScoreRepository, roomClientService, powerUpService, DEFAULT_RECONNECT_GRACE_MS);
    }

    GameService(StringRedisTemplate redisTemplate,
                SimpMessagingTemplate messagingTemplate,
                WordClientService wordClientService,
                DrawingService drawingService,
                PresenceService presenceService,
                GameRepository gameRepository,
                GameRoundRepository gameRoundRepository,
                GameScoreRepository gameScoreRepository,
                RoomClientService roomClientService,
                long reconnectGraceMs) {
        this(redisTemplate, messagingTemplate, wordClientService, drawingService, presenceService,
                gameRepository, gameRoundRepository, gameScoreRepository, roomClientService, null, reconnectGraceMs);
    }

    GameService(StringRedisTemplate redisTemplate,
                SimpMessagingTemplate messagingTemplate,
                WordClientService wordClientService,
                DrawingService drawingService,
                PresenceService presenceService,
                GameRepository gameRepository,
                GameRoundRepository gameRoundRepository,
                GameScoreRepository gameScoreRepository,
                RoomClientService roomClientService,
                PowerUpService powerUpService,
                long reconnectGraceMs) {
        this.redisTemplate = redisTemplate;
        this.messagingTemplate = messagingTemplate;
        this.wordClientService = wordClientService;
        this.drawingService = drawingService;
        this.presenceService = presenceService;
        this.gameRepository = gameRepository;
        this.gameRoundRepository = gameRoundRepository;
        this.gameScoreRepository = gameScoreRepository;
        this.roomClientService = roomClientService;
        this.powerUpService = powerUpService;
        this.reconnectGraceMs = reconnectGraceMs;
    }

    @PreDestroy
    public void shutdownScheduler() {
        pendingDisconnects.values().forEach(future -> future.cancel(false));
        pendingDisconnects.clear();
        activeTimers.values().forEach(future -> future.cancel(false));
        activeTimers.clear();
        scheduler.shutdownNow();
    }

    public GameSummaryResponse startGame(String rawRoomCode, String callerGuestId) {
        if (rawRoomCode == null || rawRoomCode.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Room code is required");
        }
        if (callerGuestId == null || callerGuestId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Caller identity required");
        }

        String roomCode = rawRoomCode.trim().toUpperCase();
        synchronized (roomStartLocks.computeIfAbsent(roomCode, k -> new Object())) {
            String roomKey = "room:" + roomCode;
            Map<Object, Object> roomData = redisTemplate.opsForHash().entries(roomKey);

            if (roomData == null || roomData.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Room not found: " + roomCode);
            }

            String hostGuestId = (String) roomData.get("hostGuestId");
            if (!callerGuestId.equals(hostGuestId)) {
                log.warn("Non-host ({}) attempted to start game in room [{}]", callerGuestId, roomCode);
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the host can start the game");
            }

            String roomStatus = (String) roomData.get("status");
            var valueOps = redisTemplate.opsForValue();
            String existingGameId = valueOps != null ? valueOps.get("room:" + roomCode + ":gameId") : null;
            if ("IN_PROGRESS".equalsIgnoreCase(roomStatus)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Game is already in progress for room: " + roomCode);
            }
            if (existingGameId != null && !existingGameId.isBlank()) {
                Map<Object, Object> existingGameState = redisTemplate.opsForHash().entries("game:" + existingGameId + ":state");
                if (existingGameState != null && "IN_PROGRESS".equalsIgnoreCase((String) existingGameState.get("status"))) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Game is already in progress for room: " + roomCode);
                }
            }

            Map<Object, Object> playersData = redisTemplate.opsForHash().entries("room:" + roomCode + ":players");
            if (playersData == null || playersData.size() < 2) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At least 2 players are required to start the game");
            }

            Map<Object, Object> readyData = redisTemplate.opsForHash().entries("room:" + roomCode + ":ready");
            for (Object playerObj : playersData.keySet()) {
                String playerId = (String) playerObj;
                if (!playerId.equals(hostGuestId)) {
                    String readyVal = readyData != null ? (String) readyData.get(playerId) : null;
                    if (!"true".equalsIgnoreCase(readyVal)) {
                        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "All players must be ready before starting the game");
                    }
                }
            }

            UUID roomId = roomData.containsKey("id")
                    ? UUID.fromString((String) roomData.get("id"))
                    : UUID.randomUUID();
            int totalRounds = Integer.parseInt((String) roomData.getOrDefault("rounds", "3"));
            int drawTime = Integer.parseInt((String) roomData.getOrDefault("drawTime", String.valueOf(DEFAULT_DRAW_SECONDS)));
            String category = (String) roomData.getOrDefault("category", "General");

            UUID gameId = UUID.randomUUID();
            String gameIdStr = gameId.toString();

            // Persist initial Game record in PostgreSQL
            Game initialGame = new Game(gameId, roomId, roomCode);
            initialGame.setCurrentRound(1);
            initialGame.setTotalRounds(totalRounds);
            gameRepository.save(initialGame);

            // Shuffle turn order & initialize scores in Redis
            List<String> turnOrder = new ArrayList<>();
            for (Object key : playersData.keySet()) {
                turnOrder.add((String) key);
            }
            Collections.shuffle(turnOrder);
            // Ensure host goes first if desired or keep fair shuffle; keep fair shuffle!

            String turnOrderKey = "game:" + gameIdStr + ":turn-order";
            redisTemplate.delete(turnOrderKey);
            redisTemplate.opsForList().rightPushAll(turnOrderKey, turnOrder);
            redisTemplate.expire(turnOrderKey, GAME_TTL);

            String scoresKey = "game:" + gameIdStr + ":scores";
            String countsKey = "game:" + gameIdStr + ":correct-counts";
            String metaKey = "game:" + gameIdStr + ":player-meta";
            redisTemplate.delete(scoresKey);
            redisTemplate.delete(countsKey);
            redisTemplate.delete(metaKey);
            Map<String, String> playerMeta = new HashMap<>();
            for (String guestId : turnOrder) {
                redisTemplate.opsForZSet().add(scoresKey, guestId, 0.0);
                redisTemplate.opsForHash().put(countsKey, guestId, "0");
                Object rawPlayer = playersData.get(guestId);
                if (rawPlayer instanceof String playerStr) {
                    playerMeta.put(guestId, playerStr);
                }
            }
            if (!playerMeta.isEmpty()) {
                redisTemplate.opsForHash().putAll(metaKey, playerMeta);
                redisTemplate.expire(metaKey, GAME_TTL);
            }
            redisTemplate.expire(scoresKey, GAME_TTL);
            redisTemplate.expire(countsKey, GAME_TTL);

            Map<String, String> initialState = new HashMap<>();
            initialState.put("id", gameIdStr);
            initialState.put("roomId", roomId.toString());
            initialState.put("roomCode", roomCode);
            initialState.put("status", "IN_PROGRESS");
            initialState.put("phase", "PICKING");
            initialState.put("currentRound", "1");
            initialState.put("totalRounds", String.valueOf(totalRounds));
            initialState.put("category", category);
            initialState.put("drawTime", String.valueOf(drawTime));
            initialState.put("timeLeft", String.valueOf(PICKING_SECONDS));
            initialState.put("wordLength", "0");
            initialState.put("blanks", "");

            String gameKey = "game:" + gameIdStr + ":state";
            redisTemplate.opsForHash().putAll(gameKey, initialState);
            redisTemplate.expire(gameKey, GAME_TTL);

            // Cancel any lingering completion-retry timer from the previous game before activating the rematch
            if (existingGameId != null && !existingGameId.isBlank()) {
                cancelTimer(existingGameId);
            }

            // Link room to active game
            redisTemplate.opsForValue().set("room:" + roomCode + ":gameId", gameIdStr, GAME_TTL);
            redisTemplate.opsForHash().put(roomKey, "status", "IN_PROGRESS");
            redisTemplate.expire(roomKey, GAME_TTL);
            if (roomClientService != null) {
                roomClientService.updateRoomStatus(roomCode, "IN_PROGRESS");
            }

            log.info("Started game [{}] in room [{}] with {} players and {} rounds", gameIdStr, roomCode, turnOrder.size(), totalRounds);

            startRound(gameIdStr, 1);
            return getGame(gameIdStr);
        }
    }

    public void startRound(String gameId, int roundNumber) {
        synchronized (lockFor(gameId)) {
            String gameKey = "game:" + gameId + ":state";
            Map<Object, Object> state = redisTemplate.opsForHash().entries(gameKey);
            if (state == null || state.isEmpty()) {
                cancelTimer(gameId);
                return;
            }

            String roomCode = (String) state.get("roomCode");
            String category = (String) state.getOrDefault("category", "General");
            int totalRounds = Integer.parseInt((String) state.getOrDefault("totalRounds", "3"));

            Map<Object, Object> activePlayers = redisTemplate.opsForHash().entries("room:" + roomCode + ":players");
            if (activePlayers == null || activePlayers.size() < 2) {
                endGame(gameId);
                return;
            }

            DrawerSelection drawer = selectNextDrawer(gameId, roundNumber, activePlayers);
            if (drawer == null) {
                endGame(gameId);
                return;
            }

            // Keep the prior timer alive until we are actually advancing to the next round
            // so a transient failure or lost Redis reply inside endGame(...) is still retried.
            cancelTimer(gameId);

            // Reset round-specific Redis keys
            drawingService.clearStrokes(gameId);
            if (powerUpService != null) {
                powerUpService.clearRoundPowerUps(gameId, roomCode);
            }
            redisTemplate.delete("game:" + gameId + ":guessed");
            redisTemplate.delete("game:" + gameId + ":word");
            redisTemplate.delete("game:" + gameId + ":choices");

            List<String> choices = wordClientService.fetchWords(category, 3);
            String choicesKey = "game:" + gameId + ":choices";
            redisTemplate.opsForList().rightPushAll(choicesKey, choices);
            redisTemplate.expire(choicesKey, Duration.ofSeconds(PICKING_SECONDS + 15));

            Map<String, String> updates = Map.of(
                    "phase", "PICKING",
                    "currentRound", String.valueOf(roundNumber),
                    "drawerGuestId", drawer.guestId(),
                    "drawerName", drawer.name(),
                    "timeLeft", String.valueOf(PICKING_SECONDS),
                    "wordLength", "0",
                    "blanks", "",
                    "roundStartedAt", LocalDateTime.now().toString()
            );
            redisTemplate.opsForHash().putAll(gameKey, updates);
            redisTemplate.expire(gameKey, GAME_TTL);

            log.info("Game [{}] Round {}/{}: drawer is '{}' ({}), choices={}",
                    gameId, roundNumber, totalRounds, drawer.name(), drawer.guestId(), choices);

            broadcastGameState(gameId, roomCode, "PICKING", roundNumber, totalRounds,
                    drawer.guestId(), drawer.name(), 0, "", null, PICKING_SECONDS, getScores(gameId));
            presenceService.broadcastPlayers(roomCode);

            // Private 3-word choice prompt ONLY to drawer
            messagingTemplate.convertAndSendToUser(
                    drawer.guestId(),
                    "/queue/word",
                    new WordPromptMessage(choices, null, PICKING_SECONDS)
            );

            schedulePickingCountdown(gameId, drawer.guestId(), choices.get(0));
        }
    }

    public void drawerPickedWord(String gameId, String callerGuestId, String rawWord) {
        if (gameId == null || gameId.isBlank() || callerGuestId == null || rawWord == null || rawWord.isBlank()) {
            return;
        }

        synchronized (lockFor(gameId)) {
            String gameKey = "game:" + gameId + ":state";
            Map<Object, Object> state = redisTemplate.opsForHash().entries(gameKey);
            if (state == null || state.isEmpty()) {
                return;
            }

            String roomCode = (String) state.get("roomCode");
            String phase = (String) state.get("phase");
            String drawerGuestId = (String) state.get("drawerGuestId");
            String drawerName = (String) state.get("drawerName");
            int currentRound = Integer.parseInt((String) state.getOrDefault("currentRound", "1"));
            int totalRounds = Integer.parseInt((String) state.getOrDefault("totalRounds", "3"));
            int drawTime = Integer.parseInt((String) state.getOrDefault("drawTime", String.valueOf(DEFAULT_DRAW_SECONDS)));

            if (!callerGuestId.equals(drawerGuestId)) {
                log.warn("Non-drawer ({}) attempted to pick word in game [{}]", callerGuestId, gameId);
                messagingTemplate.convertAndSendToUser(
                        callerGuestId,
                        "/queue/errors",
                        new SocketErrorMessage("NOT_ACTIVE_DRAWER", "Only the current drawer can select a word")
                );
                return;
            }

            if (!"PICKING".equalsIgnoreCase(phase)) {
                return;
            }

            String chosenWord = rawWord.trim().toLowerCase();
            List<String> validChoices = redisTemplate.opsForList().range("game:" + gameId + ":choices", 0, -1);
            if (validChoices != null && !validChoices.isEmpty()) {
                boolean matched = validChoices.stream().anyMatch(c -> c.equalsIgnoreCase(chosenWord));
                if (!matched) {
                    log.warn("Drawer ({}) submitted invalid word choice '{}' in game [{}]", callerGuestId, chosenWord, gameId);
                    messagingTemplate.convertAndSendToUser(
                            callerGuestId,
                            "/queue/errors",
                            new SocketErrorMessage("INVALID_WORD_CHOICE", "Please select one of the offered words")
                    );
                    return;
                }
            }

            cancelTimer(gameId);
            redisTemplate.delete("game:" + gameId + ":choices");

            // Store secret word in Redis with buffer past drawTime so reveal never misses it
            redisTemplate.opsForValue().set("game:" + gameId + ":word", chosenWord, Duration.ofSeconds(drawTime + 60L));

            String blanks = WordTextUtils.buildBlanks(chosenWord);
            int wordLength = chosenWord.length();

            redisTemplate.opsForHash().putAll(gameKey, Map.of(
                    "phase", "DRAWING",
                    "wordLength", String.valueOf(wordLength),
                    "blanks", blanks,
                    "timeLeft", String.valueOf(drawTime)
            ));

            log.info("Game [{}] Round {}: drawer '{}' selected a {}-letter word", gameId, currentRound, drawerName, wordLength);

            if (powerUpService != null) {
                powerUpService.initializeRoundPowerUps(gameId, roomCode, drawerGuestId, drawTime);
            }

            broadcastGameState(gameId, roomCode, "DRAWING", currentRound, totalRounds,
                    drawerGuestId, drawerName, wordLength, blanks, null, drawTime, getScores(gameId));

            // Confirm private word to drawer
            messagingTemplate.convertAndSendToUser(
                    drawerGuestId,
                    "/queue/word",
                    new WordPromptMessage(null, chosenWord, drawTime)
            );

            scheduleDrawingCountdown(gameId);
        }
    }

    public void submitGuess(String rawRoomCode, String guestId, String guestName, String guestColor, String rawGuess) {
        if (rawRoomCode == null || guestId == null || rawGuess == null || rawGuess.isBlank()) {
            return;
        }

        String roomCode = rawRoomCode.trim().toUpperCase();
        String gameId = redisTemplate.opsForValue().get("room:" + roomCode + ":gameId");
        if (gameId == null || gameId.isBlank()) {
            return;
        }

        synchronized (lockFor(gameId)) {
            String gameKey = "game:" + gameId + ":state";
            Map<Object, Object> state = redisTemplate.opsForHash().entries(gameKey);
            if (state == null || state.isEmpty()) {
                return;
            }

            String phase = (String) state.get("phase");
            if (!"DRAWING".equalsIgnoreCase(phase)) {
                return;
            }

            String drawerGuestId = (String) state.get("drawerGuestId");
            if (guestId.equals(drawerGuestId)) {
                messagingTemplate.convertAndSendToUser(
                        guestId,
                        "/queue/errors",
                        new SocketErrorMessage("DRAWER_CANNOT_GUESS", "You cannot guess your own word")
                );
                return;
            }

            String guessedKey = "game:" + gameId + ":guessed";
            if (Boolean.TRUE.equals(redisTemplate.opsForSet().isMember(guessedKey, guestId))) {
                messagingTemplate.convertAndSendToUser(
                        guestId,
                        "/queue/errors",
                        new SocketErrorMessage("ALREADY_GUESSED", "You have already guessed the word this round")
                );
                return;
            }

            String secretWord = redisTemplate.opsForValue().get("game:" + gameId + ":word");
            if (secretWord == null || secretWord.isBlank()) {
                return;
            }

            String trimmedGuess = rawGuess.trim();
            String normalizedGuess = trimmedGuess.toLowerCase();
            String normalizedSecret = secretWord.trim().toLowerCase();
            String safeName = (guestName != null && !guestName.isBlank()) ? guestName : "Player";
            String safeColor = (guestColor != null && !guestColor.isBlank()) ? guestColor : "#4ECDC4";

            if (normalizedGuess.equals(normalizedSecret)) {
                handleCorrectGuess(gameId, roomCode, state, guestId, safeName, safeColor);
                return;
            }

            if (WordTextUtils.levenshteinDistance(normalizedGuess, normalizedSecret) == 1) {
                log.info("Close guess '{}' from '{}' in game [{}]", trimmedGuess, safeName, gameId);
                messagingTemplate.convertAndSendToUser(
                        guestId,
                        "/queue/chat",
                        new ChatMessageEvent("SYSTEM", "Hint", "#F59E0B",
                                "'" + trimmedGuess + "' is very close!", "CLOSE", 0)
                );
                return;
            }

            messagingTemplate.convertAndSend(
                    "/topic/room/" + roomCode + "/chat",
                    new ChatMessageEvent(guestId, safeName, safeColor, trimmedGuess, "GUESS", 0)
            );
        }
    }

    public void endRound(String gameId) {
        if (gameId == null || gameId.isBlank()) {
            return;
        }

        synchronized (lockFor(gameId)) {
            String gameKey = "game:" + gameId + ":state";
            Map<Object, Object> state = redisTemplate.opsForHash().entries(gameKey);
            if (state == null || state.isEmpty()) {
                return;
            }

            String phase = (String) state.get("phase");
            if ("REVEAL".equalsIgnoreCase(phase) || "GAME_OVER".equalsIgnoreCase(phase)) {
                return;
            }

            String roomCode = (String) state.get("roomCode");
            String drawerGuestId = (String) state.get("drawerGuestId");
            String drawerName = (String) state.get("drawerName");
            int currentRound = Integer.parseInt((String) state.getOrDefault("currentRound", "1"));
            int totalRounds = Integer.parseInt((String) state.getOrDefault("totalRounds", "3"));
            int wordLength = Integer.parseInt((String) state.getOrDefault("wordLength", "0"));
            String blanks = (String) state.getOrDefault("blanks", "");
            String secretWord = redisTemplate.opsForValue().get("game:" + gameId + ":word");
            if (secretWord == null) {
                secretWord = "";
            }

            Long guessedCount = redisTemplate.opsForSet().size("game:" + gameId + ":guessed");
            long correctGuessers = guessedCount != null ? guessedCount : 0L;

            // Persist completed round in PostgreSQL BEFORE awarding bonus or cancelling timers
            // so a transient persistence failure never stops the timer or doubles drawer points on retry
            String startedAtRaw = (String) state.get("roundStartedAt");
            LocalDateTime startedAt = (startedAtRaw != null && !startedAtRaw.isBlank())
                    ? LocalDateTime.parse(startedAtRaw)
                    : LocalDateTime.now();

            if (!secretWord.isBlank() && drawerGuestId != null) {
                gameRoundRepository.save(new GameRound(
                        UUID.fromString(gameId),
                        currentRound,
                        drawerGuestId,
                        drawerName != null ? drawerName : "Drawer",
                        secretWord,
                        startedAt,
                        LocalDateTime.now()
                ));
            }

            cancelTimer(gameId);
            if (powerUpService != null) {
                powerUpService.clearRoundPowerUps(gameId, roomCode);
            }

            if (correctGuessers > 0 && drawerGuestId != null) {
                double drawerBonus = 100.0 * correctGuessers;
                redisTemplate.opsForZSet().incrementScore("game:" + gameId + ":scores", drawerGuestId, drawerBonus);
                log.info("Awarded drawer '{}' ({}) +{} bonus pts for {} correct guesses",
                        drawerName, drawerGuestId, (int) drawerBonus, correctGuessers);
            }

            Map<String, String> revealUpdates = new HashMap<>();
            revealUpdates.put("phase", "REVEAL");
            revealUpdates.put("timeLeft", String.valueOf(REVEAL_SECONDS));
            if (!secretWord.isBlank()) {
                revealUpdates.put("lastWord", secretWord);
            }
            redisTemplate.opsForHash().putAll(gameKey, revealUpdates);

            List<PlayerScoreDto> scores = getScores(gameId);
            broadcastGameState(gameId, roomCode, "REVEAL", currentRound, totalRounds,
                    drawerGuestId, drawerName, wordLength, blanks, secretWord, REVEAL_SECONDS, scores);
            presenceService.broadcastPlayers(roomCode);

            log.info("Game [{}] Round {}/{} ended. Revealed word='{}'", gameId, currentRound, totalRounds, secretWord);

            scheduleRevealCountdown(gameId, currentRound, totalRounds, secretWord);
        }
    }

    public void endGame(String gameId) {
        if (gameId == null || gameId.isBlank()) {
            return;
        }

        synchronized (lockFor(gameId)) {
            String gameKey = "game:" + gameId + ":state";
            Map<Object, Object> state = redisTemplate.opsForHash().entries(gameKey);
            if (state == null || state.isEmpty()) {
                cancelTimer(gameId);
                return;
            }
            String existingStatus = (String) state.get("status");
            String existingPhase = (String) state.get("phase");
            if ("FINISHED".equalsIgnoreCase(existingStatus) || "GAME_OVER".equalsIgnoreCase(existingPhase)) {
                if (needsCompletionNotification(state)) {
                    String roomCode = (String) state.get("roomCode");
                    String drawerGuestId = (String) state.get("drawerGuestId");
                    String drawerName = (String) state.get("drawerName");
                    int currentRound = Integer.parseInt((String) state.getOrDefault("currentRound", "1"));
                    int totalRounds = Integer.parseInt((String) state.getOrDefault("totalRounds", "3"));
                    String lastWord = resolveLastWord(gameId, state);
                    List<PlayerScoreDto> finalScores = getScores(gameId);
                    completeGameOverNotifications(gameId, gameKey, roomCode, currentRound, totalRounds,
                            drawerGuestId, drawerName, lastWord, finalScores);
                    return;
                }
                cancelTimer(gameId);
                return;
            }

            String roomCode = (String) state.get("roomCode");
            String drawerGuestId = (String) state.get("drawerGuestId");
            String drawerName = (String) state.get("drawerName");
            int currentRound = Integer.parseInt((String) state.getOrDefault("currentRound", "1"));
            int totalRounds = Integer.parseInt((String) state.getOrDefault("totalRounds", "3"));
            String lastWord = resolveLastWord(gameId, state);
            String safeDrawerName = (drawerName != null && drawerName.length() > 50)
                    ? drawerName.substring(0, 50)
                    : drawerName;

            List<PlayerScoreDto> finalScores = getScores(gameId);

            // Persist final scores & update game status BEFORE cancelling timers or flipping Redis to GAME_OVER
            // so a transient DB failure allows an active countdown tick to retry cleanly
            UUID gameUuid = UUID.fromString(gameId);
            List<GameScore> existingSavedScores = gameScoreRepository.findByGameIdOrderByScoreDesc(gameUuid);
            if (existingSavedScores == null || existingSavedScores.isEmpty()) {
                List<GameScore> scoreEntities = new ArrayList<>();
                for (PlayerScoreDto dto : finalScores) {
                    scoreEntities.add(new GameScore(
                            gameUuid,
                            dto.guestId(),
                            dto.name(),
                            dto.color(),
                            dto.score(),
                            dto.correctGuesses()
                    ));
                }
                if (!scoreEntities.isEmpty()) {
                    gameScoreRepository.saveAll(scoreEntities);
                }
            }

            final String finalWordToSave = (lastWord != null && !lastWord.isBlank()) ? lastWord : null;
            gameRepository.findById(gameUuid).ifPresent(game -> {
                game.setStatus("FINISHED");
                game.setEndedAt(LocalDateTime.now());
                game.setCurrentRound(currentRound);
                game.setTotalRounds(totalRounds);
                game.setDrawerGuestId(drawerGuestId);
                game.setDrawerName(safeDrawerName);
                if (finalWordToSave != null) {
                    game.setFinalWord(finalWordToSave);
                }
                gameRepository.save(game);
            });

            // Atomically record leaderboard score + display name + recorded marker in one Lua script BEFORE cancelling the timer
            // so retries after timeouts or partial failures can never double-count a player or freeze completion.
            String recordedKey = "game:" + gameId + ":leaderboard-recorded";
            String ttlSeconds = String.valueOf(GAME_TTL.toSeconds());
            List<String> scriptKeys = List.of(
                    recordedKey,
                    LeaderboardService.LEADERBOARD_KEY,
                    LeaderboardService.LEADERBOARD_NAMES_KEY
            );
            for (PlayerScoreDto dto : finalScores) {
                if (dto.score() <= 0 || dto.guestId() == null || dto.guestId().isBlank()) {
                    continue;
                }
                String displayName = (dto.name() != null && !dto.name().isBlank()) ? dto.name().trim() : "Player";
                redisTemplate.execute(
                        RECORD_LEADERBOARD_SCRIPT,
                        scriptKeys,
                        dto.guestId(),
                        String.valueOf(dto.score()),
                        displayName,
                        ttlSeconds
                );
            }

            // Complete all retryable Redis cleanup/state mutations and the player-list refresh
            // BEFORE flipping game state to GAME_OVER or cancelling the timer so any transient
            // Redis failure is retried cleanly by the next REVEAL countdown tick without dropping GAME_OVER.
            if (powerUpService != null) {
                powerUpService.clearRoundPowerUps(gameId, roomCode);
            }

            if (roomCode != null) {
                // Clear ready flags before marking the room FINISHED so a rematch requires fresh readiness
                redisTemplate.delete("room:" + roomCode + ":ready");
                redisTemplate.opsForHash().put("room:" + roomCode, "status", "FINISHED");
                presenceService.broadcastPlayers(roomCode);
            }

            Map<String, String> endUpdates = new HashMap<>();
            endUpdates.put("status", "FINISHED");
            endUpdates.put("phase", "GAME_OVER");
            endUpdates.put("timeLeft", "0");
            // Written atomically with GAME_OVER so a lost Redis reply still triggers room-sync & GAME_OVER retry
            endUpdates.put("gameOverSent", "false");
            if (lastWord != null && !lastWord.isBlank()) {
                endUpdates.put("lastWord", lastWord);
            }
            redisTemplate.opsForHash().putAll(gameKey, endUpdates);

            completeGameOverNotifications(gameId, gameKey, roomCode, currentRound, totalRounds,
                    drawerGuestId, drawerName, lastWord, finalScores);
        }
    }

    private void completeGameOverNotifications(String gameId, String gameKey, String roomCode,
                                               int currentRound, int totalRounds,
                                               String drawerGuestId, String drawerName,
                                               String lastWord, List<PlayerScoreDto> finalScores) {
        if (roomCode != null && !roomCode.isBlank()) {
            synchronized (roomStartLocks.computeIfAbsent(roomCode.trim().toUpperCase(), k -> new Object())) {
                var valueOps = redisTemplate.opsForValue();
                String activeGameId = valueOps != null ? valueOps.get("room:" + roomCode + ":gameId") : null;
                if (activeGameId != null && !activeGameId.isBlank() && !gameId.equals(activeGameId)) {
                    log.info("Skipping stale GAME_OVER notification for superseded game [{}] in room [{}] (active game=[{}])",
                            gameId, roomCode, activeGameId);
                    cancelTimer(gameId);
                    redisTemplate.opsForHash().put(gameKey, "gameOverSent", "true");
                    return;
                }

                if (roomClientService != null) {
                    roomClientService.updateRoomStatus(roomCode, "FINISHED");
                }

                log.info("Game [{}] in room [{}] finished at round {}/{}. Final standings count={}",
                        gameId, roomCode, currentRound, totalRounds, finalScores.size());

                broadcastGameState(gameId, roomCode, "GAME_OVER", currentRound, totalRounds,
                        drawerGuestId, drawerName, 0, "", lastWord, 0, finalScores);

                redisTemplate.opsForHash().put(gameKey, "gameOverSent", "true");
                cancelTimer(gameId);
            }
            return;
        }

        redisTemplate.opsForHash().put(gameKey, "gameOverSent", "true");
        cancelTimer(gameId);
    }

    private boolean needsCompletionNotification(Map<Object, Object> state) {
        return state != null
                && ("FINISHED".equalsIgnoreCase((String) state.get("status"))
                        || "GAME_OVER".equalsIgnoreCase((String) state.get("phase")))
                && "false".equalsIgnoreCase((String) state.get("gameOverSent"));
    }

    private String resolveLastWord(String gameId, Map<Object, Object> state) {
        String lastWord = redisTemplate.opsForValue().get("game:" + gameId + ":word");
        if (lastWord == null || lastWord.isBlank()) {
            Object savedLastWord = state.get("lastWord");
            lastWord = savedLastWord instanceof String s ? s : null;
        }
        return lastWord;
    }

    public GameSummaryResponse getGame(String gameIdStr) {
        if (gameIdStr == null || gameIdStr.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Game ID is required");
        }

        String cleanId = gameIdStr.trim();
        UUID gameUuid;
        try {
            gameUuid = UUID.fromString(cleanId);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Game ID: " + gameIdStr);
        }

        String gameKey = "game:" + cleanId + ":state";
        Map<Object, Object> data = redisTemplate.opsForHash().entries(gameKey);

        if (data == null || data.isEmpty()) {
            Game persistedGame = gameRepository.findById(gameUuid)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Game not found: " + gameIdStr));
            List<GameRound> rounds = gameRoundRepository.findByGameIdOrderByRoundNumberAsc(gameUuid);
            GameRound lastRound = (rounds != null && !rounds.isEmpty()) ? rounds.get(rounds.size() - 1) : null;

            String resolvedWord = persistedGame.getFinalWord();
            if ((resolvedWord == null || resolvedWord.isBlank()) && lastRound != null) {
                resolvedWord = lastRound.getWord();
            }
            String resolvedDrawerId = persistedGame.getDrawerGuestId() != null
                    ? persistedGame.getDrawerGuestId()
                    : (lastRound != null ? lastRound.getDrawerGuestId() : null);
            String resolvedDrawerName = persistedGame.getDrawerName() != null
                    ? persistedGame.getDrawerName()
                    : (lastRound != null ? lastRound.getDrawerName() : null);
            int resolvedCurrentRound = lastRound != null
                    ? Math.max(persistedGame.getCurrentRound(), lastRound.getRoundNumber())
                    : Math.max(1, persistedGame.getCurrentRound());
            int resolvedTotalRounds = persistedGame.getTotalRounds() > 0
                    ? persistedGame.getTotalRounds()
                    : resolvedCurrentRound;
            String phase = "FINISHED".equalsIgnoreCase(persistedGame.getStatus()) ? "GAME_OVER" : "PICKING";
            return new GameSummaryResponse(
                    persistedGame.getId(),
                    persistedGame.getRoomCode(),
                    persistedGame.getStatus(),
                    phase,
                    resolvedDrawerId,
                    resolvedDrawerName,
                    resolvedCurrentRound,
                    resolvedTotalRounds,
                    0,
                    0,
                    "",
                    resolvedWord,
                    getScores(cleanId),
                    toRoundSummaries(rounds)
            );
        }

        String phase = (String) data.getOrDefault("phase", "PICKING");
        List<GameRound> completedRounds = gameRoundRepository.findByGameIdOrderByRoundNumberAsc(gameUuid);
        String revealedWord = null;
        if ("REVEAL".equalsIgnoreCase(phase) || "GAME_OVER".equalsIgnoreCase(phase)) {
            var valueOps = redisTemplate.opsForValue();
            revealedWord = valueOps != null ? valueOps.get("game:" + cleanId + ":word") : null;
            if (revealedWord == null || revealedWord.isBlank()) {
                Object storedLast = data.get("lastWord");
                if (storedLast instanceof String s && !s.isBlank()) {
                    revealedWord = s;
                } else if (completedRounds != null && !completedRounds.isEmpty()) {
                    revealedWord = completedRounds.get(completedRounds.size() - 1).getWord();
                }
            }
        }

        return new GameSummaryResponse(
                UUID.fromString((String) data.get("id")),
                (String) data.get("roomCode"),
                (String) data.getOrDefault("status", "IN_PROGRESS"),
                phase,
                (String) data.get("drawerGuestId"),
                (String) data.get("drawerName"),
                Integer.parseInt((String) data.getOrDefault("currentRound", "1")),
                Integer.parseInt((String) data.getOrDefault("totalRounds", "3")),
                Integer.parseInt((String) data.getOrDefault("timeLeft", "0")),
                Integer.parseInt((String) data.getOrDefault("wordLength", "0")),
                (String) data.getOrDefault("blanks", ""),
                revealedWord,
                getScores(cleanId),
                toRoundSummaries(completedRounds)
        );
    }

    private List<GameRoundSummaryDto> toRoundSummaries(List<GameRound> rounds) {
        if (rounds == null || rounds.isEmpty()) {
            return List.of();
        }
        return rounds.stream()
                .map(round -> new GameRoundSummaryDto(
                        round.getRoundNumber(),
                        round.getDrawerGuestId(),
                        round.getDrawerName(),
                        round.getWord(),
                        round.getStartedAt(),
                        round.getEndedAt()
                ))
                .toList();
    }

    public WordPromptMessage getDrawerWordPrompt(String gameId, String callerGuestId) {
        if (gameId == null || gameId.isBlank() || callerGuestId == null || callerGuestId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Game ID and Guest ID required");
        }

        String cleanId = gameId.trim();
        Map<Object, Object> data = redisTemplate.opsForHash().entries("game:" + cleanId + ":state");
        if (data == null || data.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Game not found: " + gameId);
        }

        String drawerGuestId = (String) data.get("drawerGuestId");
        if (!callerGuestId.equals(drawerGuestId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the active drawer can view the secret word");
        }

        String phase = (String) data.getOrDefault("phase", "PICKING");
        int timeLeft = Integer.parseInt((String) data.getOrDefault("timeLeft", "0"));

        if ("PICKING".equalsIgnoreCase(phase)) {
            List<String> choices = redisTemplate.opsForList().range("game:" + cleanId + ":choices", 0, -1);
            return new WordPromptMessage(choices != null ? choices : List.of(), null, timeLeft);
        }

        if ("DRAWING".equalsIgnoreCase(phase)) {
            String word = redisTemplate.opsForValue().get("game:" + cleanId + ":word");
            return new WordPromptMessage(List.of(), word, timeLeft);
        }

        return new WordPromptMessage(List.of(), null, timeLeft);
    }

    public List<PlayerScoreDto> getScores(String gameId) {
        if (gameId == null || gameId.isBlank()) {
            return List.of();
        }
        String cleanId = gameId.trim();
        String roomCode = (String) redisTemplate.opsForHash().get("game:" + cleanId + ":state", "roomCode");
        Map<Object, Object> playersData = roomCode != null
                ? redisTemplate.opsForHash().entries("room:" + roomCode + ":players")
                : Map.of();
        Map<Object, Object> playerMeta = redisTemplate.opsForHash().entries("game:" + cleanId + ":player-meta");
        Map<Object, Object> countsData = redisTemplate.opsForHash().entries("game:" + cleanId + ":correct-counts");

        Set<ZSetOperations.TypedTuple<String>> tuples =
                redisTemplate.opsForZSet().reverseRangeWithScores("game:" + cleanId + ":scores", 0, -1);

        if (tuples == null || tuples.isEmpty()) {
            try {
                List<GameScore> persistedScores = gameScoreRepository.findByGameIdOrderByScoreDesc(UUID.fromString(cleanId));
                if (persistedScores != null && !persistedScores.isEmpty()) {
                    List<PlayerScoreDto> fallbackScores = new ArrayList<>(persistedScores.size());
                    for (GameScore row : persistedScores) {
                        fallbackScores.add(new PlayerScoreDto(
                                row.getGuestId(),
                                row.getGuestName(),
                                row.getColor(),
                                row.getScore(),
                                row.getCorrectGuesses()
                        ));
                    }
                    return fallbackScores;
                }
            } catch (IllegalArgumentException ignored) {
                return List.of();
            }
            return List.of();
        }

        List<PlayerScoreDto> scores = new ArrayList<>();
        for (ZSetOperations.TypedTuple<String> tuple : tuples) {
            String guestId = tuple.getValue();
            if (guestId == null) continue;
            int score = tuple.getScore() != null ? tuple.getScore().intValue() : 0;

            Object rawPlayer = (playersData != null && playersData.containsKey(guestId))
                    ? playersData.get(guestId)
                    : (playerMeta != null ? playerMeta.get(guestId) : null);
            PlayerMetaParser.ParsedPlayer parsed = PlayerMetaParser.parse(
                    rawPlayer instanceof String s ? s : null,
                    "Player",
                    "#FF6B6B"
            );

            int correctGuesses = 0;
            if (countsData != null && countsData.containsKey(guestId)) {
                correctGuesses = Integer.parseInt((String) countsData.get(guestId));
            }

            scores.add(new PlayerScoreDto(guestId, parsed.name(), parsed.color(), score, correctGuesses));
        }
        return scores;
    }

    private void handleCorrectGuess(String gameId, String roomCode, Map<Object, Object> state,
                                    String guestId, String guestName, String guestColor) {
        redisTemplate.opsForSet().add("game:" + gameId + ":guessed", guestId);
        redisTemplate.expire("game:" + gameId + ":guessed", GAME_TTL);

        int timeLeft = Integer.parseInt((String) state.getOrDefault("timeLeft", "0"));
        int totalDrawTime = Math.max(1, Integer.parseInt((String) state.getOrDefault("drawTime", String.valueOf(DEFAULT_DRAW_SECONDS))));
        int points = (int) Math.round(200.0 + 800.0 * ((double) Math.max(0, timeLeft) / totalDrawTime));

        redisTemplate.opsForZSet().incrementScore("game:" + gameId + ":scores", guestId, points);
        redisTemplate.opsForHash().increment("game:" + gameId + ":correct-counts", guestId, 1);

        log.info("Player '{}' ({}) guessed correctly in game [{}] (+{} pts, timeLeft={}/{})",
                guestName, guestId, gameId, points, timeLeft, totalDrawTime);

        messagingTemplate.convertAndSend(
                "/topic/room/" + roomCode + "/chat",
                new ChatMessageEvent(guestId, guestName, guestColor,
                        guestName + " guessed the word!", "SUCCESS", points)
        );
        presenceService.broadcastPlayers(roomCode);

        String drawerGuestId = (String) state.get("drawerGuestId");
        Map<Object, Object> activePlayers = redisTemplate.opsForHash().entries("room:" + roomCode + ":players");
        if (haveAllActiveGuessersGuessed(gameId, activePlayers, drawerGuestId)) {
            log.info("All active non-drawer players guessed correctly in game [{}]. Ending round early!", gameId);
            endRound(gameId);
        }
    }

    private boolean haveAllActiveGuessersGuessed(String gameId, Map<Object, Object> activePlayers, String drawerGuestId) {
        if (activePlayers == null || activePlayers.size() < 2) {
            return false;
        }
        var setOps = redisTemplate.opsForSet();
        Set<String> guessedMembers = setOps != null ? setOps.members("game:" + gameId + ":guessed") : null;
        if (guessedMembers == null || guessedMembers.isEmpty()) {
            return false;
        }
        int activeGuessers = 0;
        for (Object playerObj : activePlayers.keySet()) {
            String playerId = (String) playerObj;
            if (!playerId.equals(drawerGuestId)) {
                activeGuessers++;
                if (!guessedMembers.contains(playerId)) {
                    return false;
                }
            }
        }
        return activeGuessers > 0;
    }

    private DrawerSelection selectNextDrawer(String gameId, int roundNumber, Map<Object, Object> activePlayers) {
        List<String> turnOrder = redisTemplate.opsForList().range("game:" + gameId + ":turn-order", 0, -1);
        if (turnOrder != null && !turnOrder.isEmpty()) {
            int startIndex = (roundNumber - 1) % turnOrder.size();
            for (int offset = 0; offset < turnOrder.size(); offset++) {
                String candidateId = turnOrder.get((startIndex + offset) % turnOrder.size());
                if (activePlayers.containsKey(candidateId)) {
                    String name = PlayerMetaParser.parse((String) activePlayers.get(candidateId), "Player", "#FF6B6B").name();
                    return new DrawerSelection(candidateId, name);
                }
            }
        }

        // Fallback to first currently connected player
        Map.Entry<Object, Object> first = activePlayers.entrySet().iterator().next();
        String guestId = (String) first.getKey();
        String name = PlayerMetaParser.parse((String) first.getValue(), "Player", "#FF6B6B").name();
        return new DrawerSelection(guestId, name);
    }

    public void onPlayerConnected(String rawRoomCode, String guestId) {
        if (rawRoomCode == null || rawRoomCode.isBlank() || guestId == null || guestId.isBlank()) {
            return;
        }
        String roomCode = rawRoomCode.trim().toUpperCase();
        cancelPendingDisconnect(roomCode, guestId);

        var valueOps = redisTemplate.opsForValue();
        String gameId = valueOps != null ? valueOps.get("room:" + roomCode + ":gameId") : null;
        if (gameId != null && !gameId.isBlank()) {
            var setOps = redisTemplate.opsForSet();
            if (setOps != null) {
                setOps.remove("game:" + gameId + ":departed", guestId);
            }
            var listOps = redisTemplate.opsForList();
            if (listOps != null) {
                String turnOrderKey = "game:" + gameId + ":turn-order";
                List<String> turnOrder = listOps.range(turnOrderKey, 0, -1);
                if (turnOrder != null && !turnOrder.contains(guestId)) {
                    listOps.rightPush(turnOrderKey, guestId);
                    redisTemplate.expire(turnOrderKey, GAME_TTL);
                }
            }
        }
    }

    public void onPlayerDisconnected(String rawRoomCode, String guestId, String guestName) {
        if (rawRoomCode == null || rawRoomCode.isBlank() || guestId == null || guestId.isBlank()) {
            return;
        }
        String roomCode = rawRoomCode.trim().toUpperCase();
        var valueOps = redisTemplate.opsForValue();
        String gameId = valueOps != null ? valueOps.get("room:" + roomCode + ":gameId") : null;
        if (gameId == null || gameId.isBlank()) {
            return;
        }

        String key = disconnectKey(roomCode, guestId);
        cancelPendingDisconnect(roomCode, guestId);

        ScheduledFuture<?> future = scheduler.schedule(() -> {
            pendingDisconnects.remove(key);
            try {
                handlePlayerLeft(roomCode, guestId, guestName);
            } catch (Exception ex) {
                log.error("Error handling disconnected player '{}' ({}) in room [{}]", guestName, guestId, roomCode, ex);
            }
        }, reconnectGraceMs, TimeUnit.MILLISECONDS);

        pendingDisconnects.put(key, future);
    }

    public void handlePlayerLeft(String rawRoomCode, String guestId, String guestName) {
        if (rawRoomCode == null || rawRoomCode.isBlank() || guestId == null || guestId.isBlank()) {
            return;
        }
        String roomCode = rawRoomCode.trim().toUpperCase();
        cancelPendingDisconnect(roomCode, guestId);

        var valueOps = redisTemplate.opsForValue();
        String gameId = valueOps != null ? valueOps.get("room:" + roomCode + ":gameId") : null;
        if (gameId == null || gameId.isBlank()) {
            return;
        }

        synchronized (lockFor(gameId)) {
            String gameKey = "game:" + gameId + ":state";
            Map<Object, Object> state = redisTemplate.opsForHash().entries(gameKey);
            if (state == null || state.isEmpty()) {
                return;
            }

            String status = (String) state.get("status");
            String phase = (String) state.get("phase");
            if ("FINISHED".equalsIgnoreCase(status) || "GAME_OVER".equalsIgnoreCase(phase)) {
                return;
            }

            Map<Object, Object> activePlayers = redisTemplate.opsForHash().entries("room:" + roomCode + ":players");
            if (activePlayers != null && activePlayers.containsKey(guestId)) {
                return;
            }

            String departedKey = "game:" + gameId + ":departed";
            var setOps = redisTemplate.opsForSet();
            boolean alreadyDeparted = setOps != null && Boolean.TRUE.equals(setOps.isMember(departedKey, guestId));

            String drawerGuestId = (String) state.get("drawerGuestId");
            String drawerName = (String) state.get("drawerName");
            String safeName = resolvePlayerName(gameId, guestId, guestName,
                    guestId.equals(drawerGuestId) ? drawerName : null);

            int remainingCount = activePlayers != null ? activePlayers.size() : 0;
            if (remainingCount < 2) {
                // Record departure once, but always retry endGame even if a prior attempt already marked the player departed
                if (!alreadyDeparted) {
                    if (setOps != null) {
                        setOps.add(departedKey, guestId);
                        redisTemplate.expire(departedKey, GAME_TTL);
                    }
                    var listOps = redisTemplate.opsForList();
                    if (listOps != null) {
                        listOps.remove("game:" + gameId + ":turn-order", 0, guestId);
                    }
                    log.info("Player '{}' ({}) left game [{}] in room [{}]. Remaining players={}; ending game.",
                            safeName, guestId, gameId, roomCode, remainingCount);
                    if (remainingCount > 0) {
                        messagingTemplate.convertAndSend(
                                "/topic/room/" + roomCode + "/chat",
                                new ChatMessageEvent("SYSTEM", "Game", "#EF4444",
                                        safeName + " left the game. Not enough players to continue.", "SYSTEM", 0)
                        );
                    }
                }
                endGame(gameId);
                return;
            }

            if (alreadyDeparted) {
                return;
            }
            if (setOps != null) {
                setOps.add(departedKey, guestId);
                redisTemplate.expire(departedKey, GAME_TTL);
            }

            var listOps = redisTemplate.opsForList();
            if (listOps != null) {
                listOps.remove("game:" + gameId + ":turn-order", 0, guestId);
            }

            if (guestId.equals(drawerGuestId)) {
                int currentRound = Integer.parseInt((String) state.getOrDefault("currentRound", "1"));
                if ("PICKING".equalsIgnoreCase(phase)) {
                    log.info("Drawer '{}' ({}) left during PICKING in game [{}] Round {}. Reassigning turn.",
                            safeName, guestId, gameId, currentRound);
                    messagingTemplate.convertAndSend(
                            "/topic/room/" + roomCode + "/chat",
                            new ChatMessageEvent("SYSTEM", "Game", "#F59E0B",
                                    safeName + " left before picking a word. Assigning a new drawer!", "SYSTEM", 0)
                    );
                    startRound(gameId, currentRound);
                } else if ("DRAWING".equalsIgnoreCase(phase)) {
                    log.info("Drawer '{}' ({}) left during DRAWING in game [{}] Round {}. Ending round early.",
                            safeName, guestId, gameId, currentRound);
                    messagingTemplate.convertAndSend(
                            "/topic/room/" + roomCode + "/chat",
                            new ChatMessageEvent("SYSTEM", "Game", "#F59E0B",
                                    safeName + " (drawer) left the room. Ending round early!", "SYSTEM", 0)
                    );
                    endRound(gameId);
                } else {
                    messagingTemplate.convertAndSend(
                            "/topic/room/" + roomCode + "/chat",
                            new ChatMessageEvent("SYSTEM", "Game", "#94A3B8",
                                    safeName + " left the room.", "SYSTEM", 0)
                    );
                }
                return;
            }

            messagingTemplate.convertAndSend(
                    "/topic/room/" + roomCode + "/chat",
                    new ChatMessageEvent("SYSTEM", "Game", "#94A3B8",
                            safeName + " left the room.", "SYSTEM", 0)
            );
            if ("DRAWING".equalsIgnoreCase(phase) && haveAllActiveGuessersGuessed(gameId, activePlayers, drawerGuestId)) {
                log.info("All remaining active non-drawer players have guessed after '{}' left game [{}]. Ending round early!",
                        safeName, gameId);
                endRound(gameId);
            }
        }
    }

    private String resolvePlayerName(String gameId, String guestId, String explicitName, String fallbackDrawerName) {
        if (explicitName != null && !explicitName.isBlank()) {
            return explicitName.trim();
        }
        Object rawMeta = redisTemplate.opsForHash().get("game:" + gameId + ":player-meta", guestId);
        if (rawMeta instanceof String metaStr && !metaStr.isBlank()) {
            return PlayerMetaParser.parse(metaStr, "Player", "#FF6B6B").name();
        }
        if (fallbackDrawerName != null && !fallbackDrawerName.isBlank()) {
            return fallbackDrawerName.trim();
        }
        return "Player";
    }

    private void schedulePickingCountdown(String gameId, String drawerGuestId, String autoPickWord) {
        AtomicReference<ScheduledFuture<?>> selfRef = new AtomicReference<>();
        ScheduledFuture<?> future = scheduler.scheduleAtFixedRate(() -> {
            try {
                synchronized (lockFor(gameId)) {
                    if (activeTimers.get(gameId) != selfRef.get()) {
                        return;
                    }
                    String gameKey = "game:" + gameId + ":state";
                    Map<Object, Object> state = redisTemplate.opsForHash().entries(gameKey);
                    if (needsCompletionNotification(state)) {
                        endGame(gameId);
                        return;
                    }
                    if (state == null || !"PICKING".equalsIgnoreCase((String) state.get("phase"))) {
                        cancelTimer(gameId);
                        return;
                    }

                    Long updated = redisTemplate.opsForHash().increment(gameKey, "timeLeft", -1);
                    int timeLeft = updated != null ? updated.intValue() : 0;

                    if (timeLeft <= 0) {
                        // Keep the PICKING timer alive until handlePlayerLeft/drawerPickedWord completes
                        // (both cancel the timer once they transition state or finish the game).
                        String roomCode = (String) state.get("roomCode");
                        String drawerName = (String) state.get("drawerName");
                        Map<Object, Object> activePlayers = redisTemplate.opsForHash().entries("room:" + roomCode + ":players");
                        if (activePlayers == null || !activePlayers.containsKey(drawerGuestId)) {
                            log.info("Word pick timed out in game [{}], and drawer '{}' ({}) is disconnected.", gameId, drawerName, drawerGuestId);
                            handlePlayerLeft(roomCode, drawerGuestId, drawerName);
                        } else {
                            log.info("Word pick timed out in game [{}]. Auto-selecting '{}'", gameId, autoPickWord);
                            drawerPickedWord(gameId, drawerGuestId, autoPickWord);
                        }
                    } else {
                        String roomCode = (String) state.get("roomCode");
                        int currentRound = Integer.parseInt((String) state.getOrDefault("currentRound", "1"));
                        int totalRounds = Integer.parseInt((String) state.getOrDefault("totalRounds", "3"));
                        String drawerName = (String) state.get("drawerName");
                        broadcastGameState(gameId, roomCode, "PICKING", currentRound, totalRounds,
                                drawerGuestId, drawerName, 0, "", null, timeLeft, getScores(gameId));
                    }
                }
            } catch (Exception ex) {
                log.error("Error in PICKING countdown for game [{}]", gameId, ex);
            }
        }, 1, 1, TimeUnit.SECONDS);

        selfRef.set(future);
        activeTimers.put(gameId, future);
    }

    private void scheduleDrawingCountdown(String gameId) {
        AtomicReference<ScheduledFuture<?>> selfRef = new AtomicReference<>();
        ScheduledFuture<?> future = scheduler.scheduleAtFixedRate(() -> {
            try {
                synchronized (lockFor(gameId)) {
                    if (activeTimers.get(gameId) != selfRef.get()) {
                        return;
                    }
                    String gameKey = "game:" + gameId + ":state";
                    Map<Object, Object> state = redisTemplate.opsForHash().entries(gameKey);
                    if (needsCompletionNotification(state)) {
                        endGame(gameId);
                        return;
                    }
                    if (state == null || !"DRAWING".equalsIgnoreCase((String) state.get("phase"))) {
                        cancelTimer(gameId);
                        return;
                    }

                    Long updated = redisTemplate.opsForHash().increment(gameKey, "timeLeft", -1);
                    int timeLeft = updated != null ? updated.intValue() : 0;

                    if (timeLeft <= 0) {
                        endRound(gameId);
                    } else {
                        String roomCode = (String) state.get("roomCode");
                        String drawerGuestId = (String) state.get("drawerGuestId");
                        String drawerName = (String) state.get("drawerName");
                        int currentRound = Integer.parseInt((String) state.getOrDefault("currentRound", "1"));
                        int totalRounds = Integer.parseInt((String) state.getOrDefault("totalRounds", "3"));
                        int wordLength = Integer.parseInt((String) state.getOrDefault("wordLength", "0"));
                        String blanks = (String) state.getOrDefault("blanks", "");
                        broadcastGameState(gameId, roomCode, "DRAWING", currentRound, totalRounds,
                                drawerGuestId, drawerName, wordLength, blanks, null, timeLeft, getScores(gameId));
                    }
                }
            } catch (Exception ex) {
                log.error("Error in DRAWING countdown for game [{}]", gameId, ex);
            }
        }, 1, 1, TimeUnit.SECONDS);

        selfRef.set(future);
        activeTimers.put(gameId, future);
    }

    private void scheduleRevealCountdown(String gameId, int completedRound, int totalRounds, String secretWord) {
        AtomicReference<ScheduledFuture<?>> selfRef = new AtomicReference<>();
        ScheduledFuture<?> future = scheduler.scheduleAtFixedRate(() -> {
            try {
                synchronized (lockFor(gameId)) {
                    if (activeTimers.get(gameId) != selfRef.get()) {
                        return;
                    }
                    String gameKey = "game:" + gameId + ":state";
                    Map<Object, Object> state = redisTemplate.opsForHash().entries(gameKey);
                    if (needsCompletionNotification(state)) {
                        endGame(gameId);
                        return;
                    }
                    if (state == null || !"REVEAL".equalsIgnoreCase((String) state.get("phase"))) {
                        cancelTimer(gameId);
                        return;
                    }

                    Long updated = redisTemplate.opsForHash().increment(gameKey, "timeLeft", -1);
                    int timeLeft = updated != null ? updated.intValue() : 0;

                    if (timeLeft <= 0) {
                        if (completedRound < totalRounds) {
                            startRound(gameId, completedRound + 1);
                        } else {
                            endGame(gameId);
                        }
                    } else {
                        String roomCode = (String) state.get("roomCode");
                        String drawerGuestId = (String) state.get("drawerGuestId");
                        String drawerName = (String) state.get("drawerName");
                        int wordLength = Integer.parseInt((String) state.getOrDefault("wordLength", "0"));
                        String blanks = (String) state.getOrDefault("blanks", "");
                        broadcastGameState(gameId, roomCode, "REVEAL", completedRound, totalRounds,
                                drawerGuestId, drawerName, wordLength, blanks, secretWord, timeLeft, getScores(gameId));
                    }
                }
            } catch (Exception ex) {
                log.error("Error in REVEAL countdown for game [{}]", gameId, ex);
            }
        }, 1, 1, TimeUnit.SECONDS);

        selfRef.set(future);
        activeTimers.put(gameId, future);
    }

    private void broadcastGameState(String gameId, String roomCode, String phase, int currentRound, int totalRounds,
                                    String drawerGuestId, String drawerName, int wordLength, String blanks,
                                    String revealedWord, int timeLeft, List<PlayerScoreDto> scores) {
        if (roomCode == null || roomCode.isBlank()) return;

        GameStateEvent event = new GameStateEvent(
                UUID.fromString(gameId),
                roomCode,
                phase,
                currentRound,
                totalRounds,
                drawerGuestId,
                drawerName,
                wordLength,
                blanks,
                revealedWord,
                timeLeft,
                scores
        );
        messagingTemplate.convertAndSend("/topic/room/" + roomCode + "/game-state", event);
    }

    private Object lockFor(String gameId) {
        return gameLocks.computeIfAbsent(gameId, k -> new Object());
    }

    private void cancelTimer(String gameId) {
        ScheduledFuture<?> existing = activeTimers.remove(gameId);
        if (existing != null) {
            existing.cancel(false);
        }
    }

    private void cancelPendingDisconnect(String roomCode, String guestId) {
        ScheduledFuture<?> existing = pendingDisconnects.remove(disconnectKey(roomCode, guestId));
        if (existing != null) {
            existing.cancel(false);
        }
    }

    private String disconnectKey(String roomCode, String guestId) {
        return roomCode + ":" + guestId;
    }

    private record DrawerSelection(String guestId, String name) {}
}
