package com.skribblepro.game.service;

import com.skribblepro.dto.PowerUpEvent;
import com.skribblepro.dto.StrokeEvent;
import com.skribblepro.dto.game.EraseRegion;
import com.skribblepro.dto.game.PowerUpStatusMessage;
import com.skribblepro.dto.game.SocketErrorMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

@Service
public class PowerUpService {

    private static final Logger log = LoggerFactory.getLogger(PowerUpService.class);

    public static final int MAX_GUESSER_TOKENS = 2;
    public static final int FREEZE_SECONDS = 3;
    public static final int FREEZE_IMMUNITY_SECONDS = 10;
    public static final int ERASE_COOLDOWN_SECONDS = 8;
    public static final int SHIELD_SECONDS = 6;
    private static final int ROUND_TTL_BUFFER_SECONDS = 60;
    private static final String FAKE_LINE_COLOR = "#94A3B8";
    private static final int FAKE_LINE_BRUSH_SIZE = 3;
    private static final int FAKE_LINE_COUNT = 5;

    private final StringRedisTemplate redisTemplate;
    private final SimpMessagingTemplate messagingTemplate;
    private final DrawingService drawingService;
    private final Random random;
    private final ConcurrentHashMap<String, Object> gameLocks = new ConcurrentHashMap<>();

    @Autowired
    public PowerUpService(StringRedisTemplate redisTemplate,
                          SimpMessagingTemplate messagingTemplate,
                          DrawingService drawingService) {
        this(redisTemplate, messagingTemplate, drawingService, ThreadLocalRandom.current());
    }

    PowerUpService(StringRedisTemplate redisTemplate,
                   SimpMessagingTemplate messagingTemplate,
                   DrawingService drawingService,
                   Random random) {
        this.redisTemplate = redisTemplate;
        this.messagingTemplate = messagingTemplate;
        this.drawingService = drawingService;
        this.random = random;
    }

    public void initializeRoundPowerUps(String gameId, String roomCode, String drawerGuestId, int drawTimeSeconds) {
        if (gameId == null || gameId.isBlank() || roomCode == null || roomCode.isBlank()) {
            return;
        }
        String cleanGameId = gameId.trim();
        String normalizedRoomCode = roomCode.trim().toUpperCase();

        synchronized (lockFor(cleanGameId)) {
            clearRoundPowerUps(cleanGameId, normalizedRoomCode);

            Duration roundTtl = Duration.ofSeconds(Math.max(30, drawTimeSeconds) + ROUND_TTL_BUFFER_SECONDS);
            HashOperations<String, Object, Object> hashOps = redisTemplate.opsForHash();
            ValueOperations<String, String> valueOps = redisTemplate.opsForValue();

            if (hashOps != null) {
                String drawerPowersKey = drawerPowersKey(cleanGameId);
                hashOps.putAll(drawerPowersKey, Map.of("shield", "1", "hint", "1"));
                redisTemplate.expire(drawerPowersKey, roundTtl);
            }

            Set<String> activeIds = collectParticipantIds(cleanGameId, normalizedRoomCode, true);
            for (String guestId : activeIds) {
                boolean isDrawer = guestId.equals(drawerGuestId);
                if (!isDrawer && valueOps != null) {
                    valueOps.set(tokensKey(cleanGameId, guestId), String.valueOf(MAX_GUESSER_TOKENS), roundTtl);
                }

                PowerUpStatusMessage status = isDrawer
                        ? new PowerUpStatusMessage(true, 0, 0, true, true, 0, 0, 0, 0)
                        : new PowerUpStatusMessage(false, MAX_GUESSER_TOKENS, MAX_GUESSER_TOKENS, false, false, 0, 0, 0, 0);
                pushStatus(guestId, status);
            }

            log.info("Initialized Sprint 5 power-ups for game [{}] room [{}] ({} active players, drawer={})",
                    cleanGameId, normalizedRoomCode, activeIds.size(), drawerGuestId);
        }
    }

    public void clearRoundPowerUps(String gameId, String roomCode) {
        if (gameId == null || gameId.isBlank()) {
            return;
        }
        String cleanGameId = gameId.trim();
        String normalizedRoomCode = roomCode != null ? roomCode.trim().toUpperCase() : null;

        List<String> keysToDelete = new ArrayList<>();
        keysToDelete.add(frozenKey(cleanGameId));
        keysToDelete.add(freezeImmunityKey(cleanGameId));
        keysToDelete.add(eraseCooldownKey(cleanGameId));
        keysToDelete.add(shieldActiveKey(cleanGameId));
        keysToDelete.add(drawerPowersKey(cleanGameId));

        for (String guestId : collectParticipantIds(cleanGameId, normalizedRoomCode, false)) {
            keysToDelete.add(tokensKey(cleanGameId, guestId));
        }

        redisTemplate.delete(keysToDelete);
    }

    public PowerUpStatusMessage getPlayerStatus(String gameId, String callerGuestId) {
        if (gameId == null || gameId.isBlank() || callerGuestId == null || callerGuestId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Game ID and Guest ID are required");
        }
        String cleanGameId = gameId.trim();
        try {
            UUID.fromString(cleanGameId);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Game ID: " + gameId);
        }

        HashOperations<String, Object, Object> hashOps = redisTemplate.opsForHash();
        Map<Object, Object> state = hashOps != null ? hashOps.entries(stateKey(cleanGameId)) : Map.of();
        if (state == null || state.isEmpty()) {
            return new PowerUpStatusMessage(false, 0, MAX_GUESSER_TOKENS, false, false, 0, 0, 0, 0);
        }

        return buildStatusFromState(cleanGameId, callerGuestId, state);
    }

    public void usePowerUp(String rawRoomCode, String guestId, String guestName, String rawType) {
        if (rawRoomCode == null || rawRoomCode.isBlank() || guestId == null || guestId.isBlank()) {
            return;
        }
        if (rawType == null || rawType.isBlank()) {
            sendError(guestId, "INVALID_POWERUP", "Power-up type is required");
            return;
        }

        String roomCode = rawRoomCode.trim().toUpperCase();
        String type = rawType.trim().toUpperCase(Locale.ROOT);

        ValueOperations<String, String> valueOps = redisTemplate.opsForValue();
        String gameId = valueOps != null ? valueOps.get("room:" + roomCode + ":gameId") : null;
        if (gameId == null || gameId.isBlank()) {
            sendError(guestId, "GAME_NOT_ACTIVE", "No active game found in this room");
            return;
        }
        String cleanGameId = gameId.trim();

        synchronized (lockFor(cleanGameId)) {
            HashOperations<String, Object, Object> hashOps = redisTemplate.opsForHash();
            Map<Object, Object> state = hashOps != null ? hashOps.entries(stateKey(cleanGameId)) : Map.of();
            if (state == null || state.isEmpty()) {
                sendError(guestId, "GAME_NOT_ACTIVE", "Game state not found");
                return;
            }

            String phase = (String) state.get("phase");
            if (!"DRAWING".equalsIgnoreCase(phase)) {
                sendError(guestId, "POWERUP_INVALID_PHASE", "Power-ups can only be used while drawing");
                return;
            }

            Map<Object, Object> activePlayers = hashOps.entries("room:" + roomCode + ":players");
            if (activePlayers == null || !activePlayers.containsKey(guestId)) {
                sendError(guestId, "NOT_IN_ROOM", "Only active room players can use power-ups");
                return;
            }

            String drawerGuestId = (String) state.get("drawerGuestId");
            String drawerName = (String) state.getOrDefault("drawerName", "Drawer");
            int drawTime = parseIntOrDefault(state.get("drawTime"), 80);
            String resolvedName = resolvePlayerName(activePlayers.get(guestId), guestName);
            boolean isDrawer = guestId.equals(drawerGuestId);

            switch (type) {
                case "SHIELD" -> handleDrawerShield(cleanGameId, roomCode, guestId, resolvedName, isDrawer, drawTime, state);
                case "HINT" -> handleDrawerHint(cleanGameId, roomCode, guestId, resolvedName, isDrawer, state);
                case "FREEZE", "ERASE", "FAKE_LINES" -> handleGuesserAttack(
                        cleanGameId, roomCode, guestId, resolvedName, isDrawer, drawerGuestId, drawerName, type, drawTime, state
                );
                default -> sendError(guestId, "INVALID_POWERUP", "Unsupported power-up: " + rawType);
            }
        }
    }

    private void handleDrawerShield(String gameId, String roomCode, String guestId, String name,
                                    boolean isDrawer, int drawTimeSeconds, Map<Object, Object> state) {
        if (!isDrawer) {
            sendError(guestId, "NOT_ACTIVE_DRAWER", "Only the active drawer can activate Shield");
            return;
        }
        HashOperations<String, Object, Object> hashOps = redisTemplate.opsForHash();
        String powersKey = drawerPowersKey(gameId);
        Object shieldState = hashOps != null ? hashOps.get(powersKey, "shield") : null;
        if (!"1".equals(String.valueOf(shieldState))) {
            sendError(guestId, "POWERUP_USED", "You already used Shield this turn");
            return;
        }

        hashOps.put(powersKey, "shield", "0");
        ValueOperations<String, String> valueOps = redisTemplate.opsForValue();
        if (valueOps != null) {
            valueOps.set(shieldActiveKey(gameId), "true", Duration.ofSeconds(SHIELD_SECONDS));
        }

        log.info("Drawer '{}' ({}) activated {}s Shield in game [{}] room [{}]", name, guestId, SHIELD_SECONDS, gameId, roomCode);
        messagingTemplate.convertAndSend(
                powerUpTopic(roomCode),
                PowerUpEvent.shieldActivated(guestId, name, SHIELD_SECONDS,
                        name + " activated a " + SHIELD_SECONDS + "s Sabotage Shield!")
        );
        pushStatus(guestId, buildStatusFromState(gameId, guestId, state));
    }

    private void handleDrawerHint(String gameId, String roomCode, String guestId, String name,
                                  boolean isDrawer, Map<Object, Object> state) {
        if (!isDrawer) {
            sendError(guestId, "NOT_ACTIVE_DRAWER", "Only the active drawer can reveal a Hint");
            return;
        }
        HashOperations<String, Object, Object> hashOps = redisTemplate.opsForHash();
        String powersKey = drawerPowersKey(gameId);
        Object hintState = hashOps != null ? hashOps.get(powersKey, "hint") : null;
        if (!"1".equals(String.valueOf(hintState))) {
            sendError(guestId, "POWERUP_USED", "You already used Hint this turn");
            return;
        }

        ValueOperations<String, String> valueOps = redisTemplate.opsForValue();
        String secretWord = valueOps != null ? valueOps.get("game:" + gameId + ":word") : null;
        String currentBlanks = (String) state.getOrDefault("blanks", "");
        WordTextUtils.HintReveal reveal = WordTextUtils.revealRandomLetter(secretWord, currentBlanks, random);
        if (reveal == null) {
            sendError(guestId, "NO_HINT_AVAILABLE", "No hidden letters left to reveal");
            return;
        }

        hashOps.put(powersKey, "hint", "0");
        hashOps.put(stateKey(gameId), "blanks", reveal.blanks());

        log.info("Drawer '{}' ({}) revealed Hint index={} in game [{}] room [{}]",
                name, guestId, reveal.index(), gameId, roomCode);

        messagingTemplate.convertAndSend(
                powerUpTopic(roomCode),
                PowerUpEvent.hint(guestId, name, reveal.index(), reveal.letter(), reveal.blanks(),
                        name + " revealed a letter hint!")
        );
        pushStatus(guestId, buildStatusFromState(gameId, guestId, state));
    }

    private void handleGuesserAttack(String gameId, String roomCode, String guestId, String name,
                                     boolean isDrawer, String drawerGuestId, String drawerName,
                                     String type, int drawTimeSeconds, Map<Object, Object> state) {
        if (isDrawer) {
            sendError(guestId, "DRAWER_CANNOT_SABOTAGE", "The active drawer cannot launch sabotage attacks");
            return;
        }

        ValueOperations<String, String> valueOps = redisTemplate.opsForValue();
        if (valueOps == null) {
            return;
        }

        String playerTokensKey = tokensKey(gameId, guestId);
        String currentRaw = valueOps.get(playerTokensKey);
        int currentTokens = parseIntOrDefault(currentRaw, 0);
        if (currentRaw == null || currentTokens <= 0) {
            sendError(guestId, "NO_TOKENS_LEFT", "No sabotage tokens left this turn");
            pushStatus(guestId, buildStatusFromState(gameId, guestId, state));
            return;
        }

        Long afterDecr = valueOps.decrement(playerTokensKey);
        Duration roundTtl = Duration.ofSeconds(Math.max(30, drawTimeSeconds) + ROUND_TTL_BUFFER_SECONDS);
        if (afterDecr == null || afterDecr < 0) {
            valueOps.set(playerTokensKey, "0", roundTtl);
            sendError(guestId, "NO_TOKENS_LEFT", "No sabotage tokens left this turn");
            pushStatus(guestId, buildStatusFromState(gameId, guestId, state));
            return;
        }

        // Shield check absorbs the launched attack
        if (Boolean.TRUE.equals(redisTemplate.hasKey(shieldActiveKey(gameId)))) {
            log.info("Sabotage '{}' by '{}' ({}) absorbed by drawer Shield in game [{}] room [{}]",
                    type, name, guestId, gameId, roomCode);
            messagingTemplate.convertAndSend(
                    powerUpTopic(roomCode),
                    PowerUpEvent.shieldBlocked(guestId, name, drawerName,
                            "Shield absorbed " + name + "'s " + prettyName(type) + " attack!")
            );
            pushStatus(guestId, buildStatusFromState(gameId, guestId, state));
            return;
        }

        switch (type) {
            case "FREEZE" -> executeFreeze(gameId, roomCode, guestId, name, drawerGuestId, drawerName, playerTokensKey, roundTtl, state, valueOps);
            case "ERASE" -> executeErase(gameId, roomCode, guestId, name, drawerName, playerTokensKey, roundTtl, state, valueOps);
            case "FAKE_LINES" -> executeFakeLines(gameId, roomCode, guestId, name, drawerName, state);
            default -> { }
        }
    }

    private void executeFreeze(String gameId, String roomCode, String guestId, String name,
                               String drawerGuestId, String drawerName, String playerTokensKey,
                               Duration roundTtl, Map<Object, Object> state, ValueOperations<String, String> valueOps) {
        if (Boolean.TRUE.equals(redisTemplate.hasKey(frozenKey(gameId)))) {
            refundToken(playerTokensKey, roundTtl, valueOps);
            sendError(guestId, "DRAWER_FROZEN", "Drawer is already frozen!");
            pushStatus(guestId, buildStatusFromState(gameId, guestId, state));
            return;
        }

        Duration totalImmunityWindow = Duration.ofSeconds(FREEZE_SECONDS + FREEZE_IMMUNITY_SECONDS);
        Boolean acquired = valueOps.setIfAbsent(freezeImmunityKey(gameId), "true", totalImmunityWindow);
        if (!Boolean.TRUE.equals(acquired)) {
            refundToken(playerTokensKey, roundTtl, valueOps);
            sendError(guestId, "FREEZE_IMMUNITY", "Drawer is immune! Wait for the 10s recovery cooldown.");
            pushStatus(guestId, buildStatusFromState(gameId, guestId, state));
            return;
        }

        valueOps.set(frozenKey(gameId), "true", Duration.ofSeconds(FREEZE_SECONDS));
        log.info("Guesser '{}' ({}) froze drawer '{}' in game [{}] room [{}] for {}s",
                name, guestId, drawerName, gameId, roomCode, FREEZE_SECONDS);

        messagingTemplate.convertAndSend(
                powerUpTopic(roomCode),
                PowerUpEvent.freeze(guestId, name, drawerName, FREEZE_SECONDS,
                        name + " froze " + drawerName + " for " + FREEZE_SECONDS + "s!")
        );
        pushStatus(guestId, buildStatusFromState(gameId, guestId, state));
        if (drawerGuestId != null && !drawerGuestId.isBlank()) {
            pushStatus(drawerGuestId, buildStatusFromState(gameId, drawerGuestId, state));
        }
    }

    private void executeErase(String gameId, String roomCode, String guestId, String name, String drawerName,
                              String playerTokensKey, Duration roundTtl, Map<Object, Object> state,
                              ValueOperations<String, String> valueOps) {
        Boolean acquired = valueOps.setIfAbsent(
                eraseCooldownKey(gameId), "true", Duration.ofSeconds(ERASE_COOLDOWN_SECONDS)
        );
        if (!Boolean.TRUE.equals(acquired)) {
            refundToken(playerTokensKey, roundTtl, valueOps);
            sendError(guestId, "ERASE_COOLDOWN", "Canvas was recently erased! Please wait 8s between erases.");
            pushStatus(guestId, buildStatusFromState(gameId, guestId, state));
            return;
        }

        double width = roundCoord(0.48 + random.nextDouble() * 0.06);
        double height = roundCoord(0.52 + random.nextDouble() * 0.04);
        double x = roundCoord(0.04 + random.nextDouble() * (0.92 - width));
        double y = roundCoord(0.04 + random.nextDouble() * (0.92 - height));
        EraseRegion region = new EraseRegion(x, y, width, height);

        drawingService.recordStrokeOnly(gameId, StrokeEvent.eraseRect(x, y, width, height));

        log.info("Guesser '{}' ({}) erased canvas region {} in game [{}] room [{}]",
                name, guestId, region, gameId, roomCode);

        messagingTemplate.convertAndSend(
                powerUpTopic(roomCode),
                PowerUpEvent.erase(guestId, name, drawerName, region, name + " erased part of the canvas!")
        );
        pushStatus(guestId, buildStatusFromState(gameId, guestId, state));
    }

    private void executeFakeLines(String gameId, String roomCode, String guestId, String name,
                                  String drawerName, Map<Object, Object> state) {
        List<StrokeEvent> fakeStrokes = new ArrayList<>(FAKE_LINE_COUNT);
        for (int i = 0; i < FAKE_LINE_COUNT; i++) {
            double x1 = roundCoord(0.08 + random.nextDouble() * 0.84);
            double y1 = roundCoord(0.08 + random.nextDouble() * 0.84);
            double x2 = roundCoord(0.08 + random.nextDouble() * 0.84);
            double y2 = roundCoord(0.08 + random.nextDouble() * 0.84);
            fakeStrokes.add(StrokeEvent.draw(x1, y1, x2, y2, FAKE_LINE_COLOR, FAKE_LINE_BRUSH_SIZE));
        }

        drawingService.recordStrokesOnly(gameId, fakeStrokes);

        log.info("Guesser '{}' ({}) injected {} fake lines in game [{}] room [{}]",
                name, guestId, FAKE_LINE_COUNT, gameId, roomCode);

        messagingTemplate.convertAndSend(
                powerUpTopic(roomCode),
                PowerUpEvent.fakeLines(guestId, name, drawerName, fakeStrokes,
                        name + " added " + FAKE_LINE_COUNT + " fake gray lines!")
        );
        pushStatus(guestId, buildStatusFromState(gameId, guestId, state));
    }

    private PowerUpStatusMessage buildStatusFromState(String gameId, String callerGuestId, Map<Object, Object> state) {
        String phase = (String) state.getOrDefault("phase", "PICKING");
        String drawerGuestId = (String) state.get("drawerGuestId");
        boolean isDrawer = callerGuestId.equals(drawerGuestId);

        if (!"DRAWING".equalsIgnoreCase(phase)) {
            return new PowerUpStatusMessage(isDrawer, 0, isDrawer ? 0 : MAX_GUESSER_TOKENS, false, false, 0, 0, 0, 0);
        }

        int tokensRemaining = 0;
        boolean shieldAvailable = false;
        boolean hintAvailable = false;

        if (isDrawer) {
            HashOperations<String, Object, Object> hashOps = redisTemplate.opsForHash();
            Map<Object, Object> drawerPowers = hashOps != null ? hashOps.entries(drawerPowersKey(gameId)) : Map.of();
            shieldAvailable = drawerPowers != null && "1".equals(String.valueOf(drawerPowers.get("shield")));
            hintAvailable = drawerPowers != null && "1".equals(String.valueOf(drawerPowers.get("hint")));
        } else {
            ValueOperations<String, String> valueOps = redisTemplate.opsForValue();
            String rawTokens = valueOps != null ? valueOps.get(tokensKey(gameId, callerGuestId)) : null;
            tokensRemaining = Math.max(0, parseIntOrDefault(rawTokens, 0));
        }

        int freezeRemaining = readPositiveTtl(frozenKey(gameId));
        int shieldRemaining = readPositiveTtl(shieldActiveKey(gameId));
        int immunityRemaining = readPositiveTtl(freezeImmunityKey(gameId));
        int eraseRemaining = readPositiveTtl(eraseCooldownKey(gameId));

        return new PowerUpStatusMessage(
                isDrawer,
                tokensRemaining,
                isDrawer ? 0 : MAX_GUESSER_TOKENS,
                shieldAvailable,
                hintAvailable,
                freezeRemaining,
                shieldRemaining,
                immunityRemaining,
                eraseRemaining
        );
    }

    private Set<String> collectParticipantIds(String gameId, String roomCode, boolean activeOnly) {
        Set<String> ids = new LinkedHashSet<>();
        HashOperations<String, Object, Object> hashOps = redisTemplate.opsForHash();
        if (hashOps == null) {
            return ids;
        }
        if (roomCode != null && !roomCode.isBlank()) {
            Map<Object, Object> active = hashOps.entries("room:" + roomCode + ":players");
            if (active != null) {
                for (Object key : active.keySet()) {
                    if (key != null) {
                        ids.add(String.valueOf(key));
                    }
                }
            }
        }
        if (!activeOnly) {
            Map<Object, Object> meta = hashOps.entries("game:" + gameId + ":player-meta");
            if (meta != null) {
                for (Object key : meta.keySet()) {
                    if (key != null) {
                        ids.add(String.valueOf(key));
                    }
                }
            }
        }
        return ids;
    }

    private void refundToken(String playerTokensKey, Duration roundTtl, ValueOperations<String, String> valueOps) {
        valueOps.increment(playerTokensKey);
        redisTemplate.expire(playerTokensKey, roundTtl);
    }

    private int readPositiveTtl(String key) {
        Long ttl = redisTemplate.getExpire(key, TimeUnit.SECONDS);
        return (ttl != null && ttl > 0) ? ttl.intValue() : 0;
    }

    private void pushStatus(String guestId, PowerUpStatusMessage status) {
        if (guestId == null || guestId.isBlank() || status == null) {
            return;
        }
        messagingTemplate.convertAndSendToUser(guestId, "/queue/power-ups", status);
    }

    private void sendError(String guestId, String code, String message) {
        if (guestId == null || guestId.isBlank()) {
            return;
        }
        messagingTemplate.convertAndSendToUser(guestId, "/queue/errors", new SocketErrorMessage(code, message));
    }

    private String resolvePlayerName(Object rawMeta, String fallbackName) {
        if (fallbackName != null && !fallbackName.isBlank()) {
            return fallbackName.trim();
        }
        if (rawMeta instanceof String s && !s.isBlank()) {
            return PlayerMetaParser.parse(s, "Player", "#4ECDC4").name();
        }
        return "Player";
    }

    private String prettyName(String type) {
        return switch (type) {
            case "FREEZE" -> "Freeze";
            case "ERASE" -> "Erase";
            case "FAKE_LINES" -> "Fake Lines";
            case "SHIELD" -> "Shield";
            case "HINT" -> "Hint";
            default -> type;
        };
    }

    private int parseIntOrDefault(Object raw, int defaultVal) {
        if (raw == null) return defaultVal;
        try {
            return Integer.parseInt(String.valueOf(raw).trim());
        } catch (NumberFormatException ex) {
            return defaultVal;
        }
    }

    private double roundCoord(double val) {
        return Math.round(val * 10000.0) / 10000.0;
    }

    private Object lockFor(String gameId) {
        return gameLocks.computeIfAbsent(gameId, k -> new Object());
    }

    private String powerUpTopic(String roomCode) {
        return "/topic/room/" + roomCode + "/power-ups";
    }

    private String stateKey(String gameId) {
        return "game:" + gameId + ":state";
    }

    private String tokensKey(String gameId, String guestId) {
        return "game:" + gameId + ":tokens:" + guestId;
    }

    private String drawerPowersKey(String gameId) {
        return "game:" + gameId + ":drawer-powers";
    }

    private String frozenKey(String gameId) {
        return "game:" + gameId + ":frozen";
    }

    private String freezeImmunityKey(String gameId) {
        return "game:" + gameId + ":freeze-immunity";
    }

    private String eraseCooldownKey(String gameId) {
        return "game:" + gameId + ":erase-cooldown";
    }

    private String shieldActiveKey(String gameId) {
        return "game:" + gameId + ":shield-active";
    }
}
