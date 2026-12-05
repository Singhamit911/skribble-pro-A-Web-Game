package com.skribblepro.game.service;

import com.skribblepro.dto.room.RoomPlayerDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class PresenceService {

    private static final Logger log = LoggerFactory.getLogger(PresenceService.class);
    private static final Duration ROOM_TTL = Duration.ofHours(4);

    private final StringRedisTemplate redisTemplate;
    private final SimpMessagingTemplate messagingTemplate;
    private final RoomClientService roomClientService;

    public PresenceService(StringRedisTemplate redisTemplate, SimpMessagingTemplate messagingTemplate) {
        this(redisTemplate, messagingTemplate, null);
    }

    @Autowired
    public PresenceService(StringRedisTemplate redisTemplate,
                           SimpMessagingTemplate messagingTemplate,
                           RoomClientService roomClientService) {
        this.redisTemplate = redisTemplate;
        this.messagingTemplate = messagingTemplate;
        this.roomClientService = roomClientService;
    }

    public List<RoomPlayerDto> getPlayers(String rawRoomCode) {
        if (rawRoomCode == null) return List.of();
        String roomCode = rawRoomCode.trim().toUpperCase();
        String roomKey = "room:" + roomCode;
        String playersKey = "room:" + roomCode + ":players";
        String readyKey = "room:" + roomCode + ":ready";

        String hostGuestId = (String) redisTemplate.opsForHash().get(roomKey, "hostGuestId");
        Map<Object, Object> playersData = redisTemplate.opsForHash().entries(playersKey);
        Map<Object, Object> readyData = redisTemplate.opsForHash().entries(readyKey);

        var valueOps = redisTemplate.opsForValue();
        String activeGameId = valueOps != null ? valueOps.get("room:" + roomCode + ":gameId") : null;
        var setOps = (activeGameId != null && !activeGameId.isBlank()) ? redisTemplate.opsForSet() : null;
        Set<String> guessedSet = setOps != null ? setOps.members("game:" + activeGameId + ":guessed") : Set.of();

        var zSetOps = (activeGameId != null && !activeGameId.isBlank()) ? redisTemplate.opsForZSet() : null;

        List<RoomPlayerDto> players = new ArrayList<>();
        if (playersData != null && !playersData.isEmpty()) {
            for (Map.Entry<Object, Object> entry : playersData.entrySet()) {
                String guestId = (String) entry.getKey();
                String val = (String) entry.getValue();
                PlayerMetaParser.ParsedPlayer parsed = PlayerMetaParser.parse(val, "Player", "#FF6B6B");
                String name = parsed.name();
                String color = parsed.color();
                boolean isHost = guestId.equals(hostGuestId);
                // Host is implicitly ready, other players rely on ready map
                boolean ready = isHost || (readyData != null && "true".equalsIgnoreCase((String) readyData.get(guestId)));

                int score = 0;
                if (zSetOps != null) {
                    Double scoreVal = zSetOps.score("game:" + activeGameId + ":scores", guestId);
                    if (scoreVal != null) {
                        score = scoreVal.intValue();
                    }
                }
                boolean hasGuessed = guessedSet != null && guessedSet.contains(guestId);

                players.add(new RoomPlayerDto(guestId, name, color, isHost, ready, score, hasGuessed));
            }
        }

        // Highest score first, then host first, then alphabetically by name
        players.sort(Comparator.comparingInt(RoomPlayerDto::score).reversed()
                .thenComparing(Comparator.comparing(RoomPlayerDto::isHost).reversed())
                .thenComparing(RoomPlayerDto::name, String.CASE_INSENSITIVE_ORDER));
        return players;
    }

    public void broadcastPlayers(String rawRoomCode) {
        if (rawRoomCode == null) return;
        String roomCode = rawRoomCode.trim().toUpperCase();
        List<RoomPlayerDto> players = getPlayers(roomCode);
        messagingTemplate.convertAndSend("/topic/room/" + roomCode + "/players", players);
        log.info("Broadcasted {} player(s) to /topic/room/{}/players", players.size(), roomCode);
    }

    public void handlePlayerConnected(String rawRoomCode, String guestId, String name, String color) {
        if (rawRoomCode == null || guestId == null) return;
        String roomCode = rawRoomCode.trim().toUpperCase();
        String roomKey = "room:" + roomCode;
        String playersKey = "room:" + roomCode + ":players";

        // Check if room exists in Redis (rehydrate from Postgres if sole host reconnected to an active waiting room)
        if (Boolean.FALSE.equals(redisTemplate.hasKey(roomKey))) {
            boolean rehydrated = roomClientService != null && roomClientService.rehydrateRoomIfActive(roomCode);
            if (!rehydrated && Boolean.FALSE.equals(redisTemplate.hasKey(roomKey))) {
                log.warn("Player ({}) attempted to connect to non-existent room [{}]", guestId, roomCode);
                return;
            }
        }

        redisTemplate.opsForHash().put(playersKey, guestId, name + "|" + color);
        redisTemplate.expire(playersKey, ROOM_TTL);

        Map<Object, Object> currentPlayers = redisTemplate.opsForHash().entries(playersKey);
        redisTemplate.opsForHash().put(roomKey, "playerCount", String.valueOf(currentPlayers.size()));
        redisTemplate.expire(roomKey, ROOM_TTL);

        log.info("Player '{}' ({}) connected to room [{}]. Total in room: {}", name, guestId, roomCode, currentPlayers.size());
        if (roomClientService != null) {
            roomClientService.syncPlayerConnected(roomCode, guestId, name, color);
        }
        broadcastPlayers(roomCode);
    }

    public void toggleReady(String rawRoomCode, String guestId) {
        if (rawRoomCode == null || guestId == null || guestId.isBlank()) return;
        String roomCode = rawRoomCode.trim().toUpperCase();
        String readyKey = "room:" + roomCode + ":ready";

        String currentVal = (String) redisTemplate.opsForHash().get(readyKey, guestId);
        boolean newReady = !"true".equalsIgnoreCase(currentVal);
        redisTemplate.opsForHash().put(readyKey, guestId, String.valueOf(newReady));
        redisTemplate.expire(readyKey, ROOM_TTL);

        log.info("Player ({}) toggled ready to {} in room [{}]", guestId, newReady, roomCode);
        broadcastPlayers(roomCode);
    }

    public void handlePlayerDisconnected(String rawRoomCode, String guestId) {
        if (rawRoomCode == null || guestId == null) return;
        String roomCode = rawRoomCode.trim().toUpperCase();
        String roomKey = "room:" + roomCode;
        String playersKey = "room:" + roomCode + ":players";
        String readyKey = "room:" + roomCode + ":ready";

        redisTemplate.opsForHash().delete(playersKey, guestId);
        redisTemplate.opsForHash().delete(readyKey, guestId);

        Map<Object, Object> remaining = redisTemplate.opsForHash().entries(playersKey);

        if (remaining == null || remaining.isEmpty()) {
            String roomStatus = (String) redisTemplate.opsForHash().get(roomKey, "status");
            if ("IN_PROGRESS".equalsIgnoreCase(roomStatus)) {
                log.info("Room [{}] has 0 active lobby sockets during IN_PROGRESS game; preserving Redis state.", roomCode);
                redisTemplate.expire(roomKey, ROOM_TTL);
                if (roomClientService != null) {
                    roomClientService.syncPlayerDisconnected(roomCode, guestId, null, null, false);
                }
                return;
            }
            log.info("Room [{}] has 0 remaining players after disconnect ({}). Cleaning up transient Redis keys while keeping WAITING room in DB.", roomCode, guestId);
            redisTemplate.delete(roomKey);
            redisTemplate.delete(playersKey);
            redisTemplate.delete(readyKey);
            if (roomClientService != null) {
                roomClientService.syncPlayerDisconnected(roomCode, guestId, null, null, false);
            }
            return;
        }

        String hostGuestId = (String) redisTemplate.opsForHash().get(roomKey, "hostGuestId");
        String newHostId = null;
        String newHostName = null;
        if (guestId.equals(hostGuestId)) {
            // Elect new host
            Map.Entry<Object, Object> nextHost = remaining.entrySet().iterator().next();
            newHostId = (String) nextHost.getKey();
            newHostName = PlayerMetaParser.parse((String) nextHost.getValue(), "Host", "#FF6B6B").name();

            redisTemplate.opsForHash().put(roomKey, "hostGuestId", newHostId);
            redisTemplate.opsForHash().put(roomKey, "hostName", newHostName);
            log.warn("Host '{}' disconnected from room [{}]. Elected new host: '{}' ({})", hostGuestId, roomCode, newHostName, newHostId);
        }

        redisTemplate.opsForHash().put(roomKey, "playerCount", String.valueOf(remaining.size()));
        redisTemplate.expire(roomKey, ROOM_TTL);
        redisTemplate.expire(playersKey, ROOM_TTL);

        if (roomClientService != null) {
            roomClientService.syncPlayerDisconnected(roomCode, guestId, newHostId, newHostName, false);
        }

        log.info("Player ({}) disconnected from room [{}]. Remaining players: {}", guestId, roomCode, remaining.size());
        broadcastPlayers(roomCode);
    }
}
