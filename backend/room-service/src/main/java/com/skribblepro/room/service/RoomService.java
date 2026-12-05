package com.skribblepro.room.service;

import com.skribblepro.dto.room.CreateRoomRequest;
import com.skribblepro.dto.room.RoomPlayerDto;
import com.skribblepro.dto.room.RoomResponse;
import com.skribblepro.room.model.Room;
import com.skribblepro.room.model.RoomPlayer;
import com.skribblepro.room.model.RoomPlayerId;
import com.skribblepro.room.repository.RoomPlayerRepository;
import com.skribblepro.room.repository.RoomRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class RoomService {

    private static final Logger log = LoggerFactory.getLogger(RoomService.class);
    private static final Duration ROOM_TTL = Duration.ofHours(4);
    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // Omit confusing letters: I, O, 0, 1
    private static final SecureRandom RANDOM = new SecureRandom();

    private final RoomRepository roomRepository;
    private final RoomPlayerRepository roomPlayerRepository;
    private final StringRedisTemplate redisTemplate;
    private final ConcurrentHashMap<String, ReentrantLock> roomLocks = new ConcurrentHashMap<>();

    public RoomService(RoomRepository roomRepository,
                       RoomPlayerRepository roomPlayerRepository,
                       StringRedisTemplate redisTemplate) {
        this.roomRepository = roomRepository;
        this.roomPlayerRepository = roomPlayerRepository;
        this.redisTemplate = redisTemplate;
    }

    @Transactional
    public RoomResponse createRoom(String hostGuestId, String hostName, String hostColor, CreateRoomRequest request) {
        String safeCategory = request.category() != null ? request.category().trim() : "General";
        if (safeCategory.length() > 50) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Category must be at most 50 characters");
        }
        String safeHostName = (hostName != null && !hostName.isBlank()) ? hostName.trim() : "Host";
        if (safeHostName.length() > 50) {
            safeHostName = safeHostName.substring(0, 50);
        }

        String roomCode = generateUniqueRoomCode();
        UUID roomId = UUID.randomUUID();

        Room room = new Room(
                roomId,
                roomCode,
                hostGuestId,
                safeHostName,
                request.rounds(),
                request.drawTime(),
                request.maxPlayers(),
                safeCategory
        );
        roomRepository.save(room);

        RoomPlayer hostPlayer = new RoomPlayer(new RoomPlayerId(roomId, hostGuestId), safeHostName, hostColor);
        roomPlayerRepository.save(hostPlayer);

        roomRepository.flush();
        roomPlayerRepository.flush();

        // Redis: cache room metadata only after DB commit succeeds (or immediately when outside a Spring TX)
        String roomKey = "room:" + roomCode;
        String playersKey = "room:" + roomCode + ":players";

        Map<String, String> roomData = Map.of(
                "id", roomId.toString(),
                "code", roomCode,
                "hostGuestId", hostGuestId,
                "hostName", safeHostName,
                "status", "WAITING",
                "maxPlayers", String.valueOf(room.getMaxPlayers()),
                "rounds", String.valueOf(room.getRounds()),
                "drawTime", String.valueOf(room.getDrawTime()),
                "category", room.getCategory(),
                "playerCount", "1"
        );
        String encodedHost = hostPlayer.getGuestName() + "|" + hostPlayer.getColor();

        Runnable cacheRoom = () -> {
            redisTemplate.opsForHash().putAll(roomKey, roomData);
            redisTemplate.expire(roomKey, ROOM_TTL);
            redisTemplate.opsForHash().put(playersKey, hostGuestId, encodedHost);
            redisTemplate.expire(playersKey, ROOM_TTL);
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    cacheRoom.run();
                }
            });
        } else {
            cacheRoom.run();
        }

        log.info("Created room [{}] in PostgreSQL and scheduled Redis cache. Host: '{}' ({})", roomCode, safeHostName, hostGuestId);

        List<RoomPlayerDto> players = List.of(new RoomPlayerDto(hostGuestId, hostPlayer.getGuestName(), hostPlayer.getColor(), true));
        return new RoomResponse(
                roomId,
                roomCode,
                hostGuestId,
                safeHostName,
                "WAITING",
                room.getMaxPlayers(),
                room.getRounds(),
                room.getDrawTime(),
                room.getCategory(),
                1,
                players
        );
    }

    public RoomResponse getRoom(String rawRoomCode) {
        String roomCode = normalizeRoomCode(rawRoomCode);
        String roomKey = "room:" + roomCode;
        String playersKey = "room:" + roomCode + ":players";

        Map<Object, Object> roomData = redisTemplate.opsForHash().entries(roomKey);

        if (roomData == null || roomData.isEmpty()) {
            log.info("Cache miss for room [{}]. Rehydrating from PostgreSQL...", roomCode);
            // Cache miss: try rehydrating from PostgreSQL
            Room room = roomRepository.findByCode(roomCode)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Room not found: " + roomCode));
            return rehydrateAndGet(room);
        }

        log.debug("Cache hit for room [{}]", roomCode);
        return buildResponseFromRedis(roomCode, roomData, playersKey);
    }

    @Transactional
    public RoomResponse joinRoom(String rawRoomCode, String guestId, String name, String color) {
        String roomCode = normalizeRoomCode(rawRoomCode);
        String roomKey = "room:" + roomCode;
        String playersKey = "room:" + roomCode + ":players";

        ReentrantLock roomLock = roomLocks.computeIfAbsent(roomCode, k -> new ReentrantLock());
        roomLock.lock();
        final boolean[] addedToRedis = {false};
        final int[] previousCount = {0};
        boolean deferredUnlock = false;
        try {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        try {
                            if (status != STATUS_COMMITTED && addedToRedis[0]) {
                                redisTemplate.opsForHash().delete(playersKey, guestId);
                                redisTemplate.opsForHash().put(roomKey, "playerCount", String.valueOf(previousCount[0]));
                            }
                        } finally {
                            roomLock.unlock();
                        }
                    }
                });
                deferredUnlock = true;
            }

            Map<Object, Object> roomData = redisTemplate.opsForHash().entries(roomKey);
            Room room;

            if (roomData == null || roomData.isEmpty()) {
                room = roomRepository.findByCode(roomCode)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Room not found: " + roomCode));
                rehydrateCache(room);
                roomData = redisTemplate.opsForHash().entries(roomKey);
            } else {
                UUID roomId = UUID.fromString((String) roomData.get("id"));
                room = roomRepository.findById(roomId).orElse(null);
            }

            String status = (String) roomData.get("status");
            if (!"WAITING".equalsIgnoreCase(status)) {
                log.warn("Join rejected: room [{}] status is {}", roomCode, status);
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot join room. Game status is " + status);
            }

            int maxPlayers = Integer.parseInt((String) roomData.getOrDefault("maxPlayers", "8"));
            Map<Object, Object> currentPlayers = redisTemplate.opsForHash().entries(playersKey);

            // Check if player is already present
            if (currentPlayers.containsKey(guestId)) {
                log.debug("Player '{}' ({}) already in room [{}] (idempotent join)", name, guestId, roomCode);
                return buildResponseFromRedis(roomCode, roomData, playersKey);
            }

            if (currentPlayers.size() >= maxPlayers) {
                log.warn("Join rejected: room [{}] is full ({}/{} players)", roomCode, currentPlayers.size(), maxPlayers);
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Room is full (max " + maxPlayers + " players)");
            }

            // Persist to PostgreSQL first
            UUID roomId = UUID.fromString((String) roomData.get("id"));
            RoomPlayer roomPlayer = new RoomPlayer(new RoomPlayerId(roomId, guestId), name, color);
            roomPlayerRepository.save(roomPlayer);
            roomPlayerRepository.flush();

            // Update Redis while holding per-room lock until TX completion
            previousCount[0] = currentPlayers.size();
            addedToRedis[0] = true;
            redisTemplate.opsForHash().put(playersKey, guestId, roomPlayer.getGuestName() + "|" + roomPlayer.getColor());
            redisTemplate.expire(playersKey, ROOM_TTL);

            int updatedCount = currentPlayers.size() + 1;
            redisTemplate.opsForHash().put(roomKey, "playerCount", String.valueOf(updatedCount));
            redisTemplate.expire(roomKey, ROOM_TTL);

            log.info("Player '{}' ({}) joined room [{}]. Total players: {}", roomPlayer.getGuestName(), guestId, roomCode, updatedCount);

            roomData.put("playerCount", String.valueOf(updatedCount));
            return buildResponseFromRedis(roomCode, roomData, playersKey);
        } finally {
            if (!deferredUnlock) {
                roomLock.unlock();
            }
        }
    }

    @Transactional
    public void leaveRoom(String rawRoomCode, String guestId) {
        String roomCode = normalizeRoomCode(rawRoomCode);
        String roomKey = "room:" + roomCode;
        String playersKey = "room:" + roomCode + ":players";

        Map<Object, Object> roomData = redisTemplate.opsForHash().entries(roomKey);
        if (roomData == null || roomData.isEmpty()) {
            return;
        }

        UUID roomId = UUID.fromString((String) roomData.get("id"));
        String hostGuestId = (String) roomData.get("hostGuestId");

        // Delete from DB and Redis
        roomPlayerRepository.deleteByIdRoomIdAndIdGuestId(roomId, guestId);
        redisTemplate.opsForHash().delete(playersKey, guestId);

        Map<Object, Object> remainingPlayers = redisTemplate.opsForHash().entries(playersKey);

        if (remainingPlayers.isEmpty()) {
            // Room is empty, finish it
            redisTemplate.delete(roomKey);
            redisTemplate.delete(playersKey);

            roomRepository.findById(roomId).ifPresent(r -> {
                r.setStatus("FINISHED");
                roomRepository.save(r);
            });
            log.info("Room [{}] is now empty. Deleting Redis keys and marking FINISHED in PostgreSQL", roomCode);
        } else {
            int newCount = remainingPlayers.size();
            redisTemplate.opsForHash().put(roomKey, "playerCount", String.valueOf(newCount));

            // If the host left, elect the next remaining player as new host
            if (guestId.equals(hostGuestId)) {
                Map.Entry<Object, Object> nextHost = remainingPlayers.entrySet().iterator().next();
                String newHostId = (String) nextHost.getKey();
                String newHostName = parseNameAndColor((String) nextHost.getValue())[0];

                redisTemplate.opsForHash().put(roomKey, "hostGuestId", newHostId);
                redisTemplate.opsForHash().put(roomKey, "hostName", newHostName);

                roomRepository.findById(roomId).ifPresent(r -> {
                    r.setHostGuestId(newHostId);
                    r.setHostName(newHostName);
                    roomRepository.save(r);
                });
                log.warn("Host '{}' left room [{}]. Elected new host: '{}' ({})", hostGuestId, roomCode, newHostName, newHostId);
            } else {
                log.info("Player ({}) left room [{}]. Remaining players: {}", guestId, roomCode, newCount);
            }

            redisTemplate.expire(roomKey, ROOM_TTL);
            redisTemplate.expire(playersKey, ROOM_TTL);
        }
    }

    private String generateUniqueRoomCode() {
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder sb = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                sb.append(CODE_CHARS.charAt(RANDOM.nextInt(CODE_CHARS.length())));
            }
            String candidateRoomCode = sb.toString();
            if (!roomRepository.existsByCode(candidateRoomCode) && Boolean.FALSE.equals(redisTemplate.hasKey("room:" + candidateRoomCode))) {
                return candidateRoomCode;
            }
        }
        throw new IllegalStateException("Failed to generate a unique room code. Please try again.");
    }

    private String normalizeRoomCode(String rawRoomCode) {
        if (rawRoomCode == null || rawRoomCode.trim().length() != 6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Room code must be exactly 6 characters");
        }
        return rawRoomCode.trim().toUpperCase();
    }

    private RoomResponse buildResponseFromRedis(String roomCode, Map<Object, Object> roomData, String playersKey) {
        String hostGuestId = (String) roomData.get("hostGuestId");
        Map<Object, Object> playerEntries = redisTemplate.opsForHash().entries(playersKey);

        List<RoomPlayerDto> players = new ArrayList<>();
        for (Map.Entry<Object, Object> entry : playerEntries.entrySet()) {
            String guestId = (String) entry.getKey();
            String val = (String) entry.getValue();
            String[] parsed = parseNameAndColor(val);
            String name = parsed[0];
            String color = parsed[1];
            boolean isHost = guestId.equals(hostGuestId);
            players.add(new RoomPlayerDto(guestId, name, color, isHost));
        }

        return new RoomResponse(
                UUID.fromString((String) roomData.get("id")),
                roomCode,
                hostGuestId,
                (String) roomData.get("hostName"),
                (String) roomData.get("status"),
                Integer.parseInt((String) roomData.getOrDefault("maxPlayers", "8")),
                Integer.parseInt((String) roomData.getOrDefault("rounds", "3")),
                Integer.parseInt((String) roomData.getOrDefault("drawTime", "80")),
                (String) roomData.getOrDefault("category", "General"),
                players.size(),
                players
        );
    }

    private RoomResponse rehydrateAndGet(Room room) {
        rehydrateCache(room);
        String roomCode = room.getCode();
        String roomKey = "room:" + roomCode;
        String playersKey = "room:" + roomCode + ":players";
        Map<Object, Object> roomData = redisTemplate.opsForHash().entries(roomKey);
        return buildResponseFromRedis(roomCode, roomData, playersKey);
    }

    private void rehydrateCache(Room room) {
        String roomCode = room.getCode();
        String roomKey = "room:" + roomCode;
        String playersKey = "room:" + roomCode + ":players";

        List<RoomPlayer> dbPlayers = roomPlayerRepository.findByIdRoomIdOrderByJoinedAtAsc(room.getId());

        Map<String, String> roomData = Map.of(
                "id", room.getId().toString(),
                "code", roomCode,
                "hostGuestId", room.getHostGuestId(),
                "hostName", room.getHostName(),
                "status", room.getStatus(),
                "maxPlayers", String.valueOf(room.getMaxPlayers()),
                "rounds", String.valueOf(room.getRounds()),
                "drawTime", String.valueOf(room.getDrawTime()),
                "category", room.getCategory(),
                "playerCount", String.valueOf(dbPlayers.size())
        );

        redisTemplate.opsForHash().putAll(roomKey, roomData);
        redisTemplate.expire(roomKey, ROOM_TTL);

        for (RoomPlayer p : dbPlayers) {
            redisTemplate.opsForHash().put(playersKey, p.getId().getGuestId(), p.getGuestName() + "|" + p.getColor());
        }
        redisTemplate.expire(playersKey, ROOM_TTL);
    }

    @Transactional
    public void syncRoomStatus(String rawRoomCode, String status) {
        if (rawRoomCode == null || rawRoomCode.trim().length() != 6 || status == null || status.isBlank()) {
            return;
        }
        String roomCode = rawRoomCode.trim().toUpperCase();
        roomRepository.findByCode(roomCode).ifPresent(room -> {
            room.setStatus(status.trim().toUpperCase());
            roomRepository.save(room);
            log.debug("Synced PostgreSQL room [{}] status -> {}", roomCode, room.getStatus());
        });
    }

    @Transactional
    public void syncPlayerConnected(String rawRoomCode, String guestId, String name, String color) {
        if (rawRoomCode == null || rawRoomCode.trim().length() != 6 || guestId == null || guestId.isBlank()) {
            return;
        }
        String roomCode = rawRoomCode.trim().toUpperCase();
        roomRepository.findByCode(roomCode).ifPresent(room -> {
            if ("FINISHED".equalsIgnoreCase(room.getStatus())) {
                return;
            }
            if (roomPlayerRepository.findByIdRoomIdAndIdGuestId(room.getId(), guestId).isEmpty()) {
                roomPlayerRepository.save(new RoomPlayer(new RoomPlayerId(room.getId(), guestId), name, color));
            }
        });
    }

    @Transactional
    public void syncPlayerDisconnected(String rawRoomCode,
                                       String guestId,
                                       String newHostGuestId,
                                       String newHostName,
                                       boolean markFinished) {
        if (rawRoomCode == null || rawRoomCode.trim().length() != 6 || guestId == null || guestId.isBlank()) {
            return;
        }
        String roomCode = rawRoomCode.trim().toUpperCase();
        roomRepository.findByCode(roomCode).ifPresent(room -> {
            roomPlayerRepository.deleteByIdRoomIdAndIdGuestId(room.getId(), guestId);
            if (newHostGuestId != null && !newHostGuestId.isBlank()) {
                room.setHostGuestId(newHostGuestId);
                String safeHostName = (newHostName != null && !newHostName.isBlank()) ? newHostName.trim() : "Host";
                room.setHostName(safeHostName.length() > 50 ? safeHostName.substring(0, 50) : safeHostName);
            }
            if (markFinished) {
                room.setStatus("FINISHED");
            }
            roomRepository.save(room);
        });
    }

    public boolean rehydrateIfActive(String rawRoomCode) {
        if (rawRoomCode == null || rawRoomCode.trim().length() != 6) {
            return false;
        }
        String roomCode = rawRoomCode.trim().toUpperCase();
        String roomKey = "room:" + roomCode;
        if (Boolean.TRUE.equals(redisTemplate.hasKey(roomKey))) {
            String status = (String) redisTemplate.opsForHash().get(roomKey, "status");
            return "WAITING".equalsIgnoreCase(status) || "IN_PROGRESS".equalsIgnoreCase(status);
        }
        return roomRepository.findByCode(roomCode)
                .filter(room -> "WAITING".equalsIgnoreCase(room.getStatus()) || "IN_PROGRESS".equalsIgnoreCase(room.getStatus()))
                .map(room -> {
                    rehydrateCache(room);
                    return true;
                })
                .orElse(false);
    }

    private String[] parseNameAndColor(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return new String[]{"Player", "#FF6B6B"};
        }
        int sep = rawValue.lastIndexOf('|');
        if (sep < 0) {
            return new String[]{rawValue, "#FF6B6B"};
        }
        String name = sep > 0 ? rawValue.substring(0, sep) : "Player";
        String color = sep + 1 < rawValue.length() ? rawValue.substring(sep + 1) : "#FF6B6B";
        return new String[]{name.isBlank() ? "Player" : name, color.isBlank() ? "#FF6B6B" : color};
    }
}
