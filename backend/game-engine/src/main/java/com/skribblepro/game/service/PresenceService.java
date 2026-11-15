package com.skribblepro.game.service;

import com.skribblepro.dto.room.RoomPlayerDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Service
public class PresenceService {

    private static final Logger log = LoggerFactory.getLogger(PresenceService.class);
    private static final Duration ROOM_TTL = Duration.ofHours(4);

    private final StringRedisTemplate redisTemplate;
    private final SimpMessagingTemplate messagingTemplate;

    public PresenceService(StringRedisTemplate redisTemplate, SimpMessagingTemplate messagingTemplate) {
        this.redisTemplate = redisTemplate;
        this.messagingTemplate = messagingTemplate;
    }

    public List<RoomPlayerDto> getPlayers(String rawCode) {
        if (rawCode == null) return List.of();
        String code = rawCode.trim().toUpperCase();
        String roomKey = "room:" + code;
        String playersKey = "room:" + code + ":players";
        String readyKey = "room:" + code + ":ready";

        String hostGuestId = (String) redisTemplate.opsForHash().get(roomKey, "hostGuestId");
        Map<Object, Object> playersData = redisTemplate.opsForHash().entries(playersKey);
        Map<Object, Object> readyData = redisTemplate.opsForHash().entries(readyKey);

        List<RoomPlayerDto> players = new ArrayList<>();
        if (playersData != null && !playersData.isEmpty()) {
            for (Map.Entry<Object, Object> entry : playersData.entrySet()) {
                String guestId = (String) entry.getKey();
                String val = (String) entry.getValue();
                String[] parts = val.split("\\|", 2);
                String name = parts.length > 0 ? parts[0] : "Player";
                String color = parts.length > 1 ? parts[1] : "#FF6B6B";
                boolean isHost = guestId.equals(hostGuestId);
                // Host is implicitly ready, other players rely on ready map
                boolean ready = isHost || (readyData != null && "true".equalsIgnoreCase((String) readyData.get(guestId)));

                players.add(new RoomPlayerDto(guestId, name, color, isHost, ready));
            }
        }

        // Host first, then alphabetically by name
        players.sort(Comparator.comparing(RoomPlayerDto::isHost).reversed()
                .thenComparing(RoomPlayerDto::name, String.CASE_INSENSITIVE_ORDER));
        return players;
    }

    public void broadcastPlayers(String rawCode) {
        if (rawCode == null) return;
        String code = rawCode.trim().toUpperCase();
        List<RoomPlayerDto> players = getPlayers(code);
        messagingTemplate.convertAndSend("/topic/room/" + code + "/players", players);
        log.info("Broadcasted {} player(s) to /topic/room/{}/players", players.size(), code);
    }

    public void handlePlayerConnected(String rawCode, String guestId, String name, String color) {
        if (rawCode == null || guestId == null) return;
        String code = rawCode.trim().toUpperCase();
        String roomKey = "room:" + code;
        String playersKey = "room:" + code + ":players";

        // Check if room exists in Redis
        if (Boolean.FALSE.equals(redisTemplate.hasKey(roomKey))) {
            log.warn("Player ({}) attempted to connect to non-existent room [{}]", guestId, code);
            return;
        }

        redisTemplate.opsForHash().put(playersKey, guestId, name + "|" + color);
        redisTemplate.expire(playersKey, ROOM_TTL);

        Map<Object, Object> currentPlayers = redisTemplate.opsForHash().entries(playersKey);
        redisTemplate.opsForHash().put(roomKey, "playerCount", String.valueOf(currentPlayers.size()));
        redisTemplate.expire(roomKey, ROOM_TTL);

        log.info("Player '{}' ({}) connected to room [{}]. Total in room: {}", name, guestId, code, currentPlayers.size());
        broadcastPlayers(code);
    }

    public void toggleReady(String rawCode, String guestId) {
        if (rawCode == null || guestId == null || guestId.isBlank()) return;
        String code = rawCode.trim().toUpperCase();
        String readyKey = "room:" + code + ":ready";

        String currentVal = (String) redisTemplate.opsForHash().get(readyKey, guestId);
        boolean newReady = !"true".equalsIgnoreCase(currentVal);
        redisTemplate.opsForHash().put(readyKey, guestId, String.valueOf(newReady));
        redisTemplate.expire(readyKey, ROOM_TTL);

        log.info("Player ({}) toggled ready to {} in room [{}]", guestId, newReady, code);
        broadcastPlayers(code);
    }

    public void handlePlayerDisconnected(String rawCode, String guestId) {
        if (rawCode == null || guestId == null) return;
        String code = rawCode.trim().toUpperCase();
        String roomKey = "room:" + code;
        String playersKey = "room:" + code + ":players";
        String readyKey = "room:" + code + ":ready";

        redisTemplate.opsForHash().delete(playersKey, guestId);
        redisTemplate.opsForHash().delete(readyKey, guestId);

        Map<Object, Object> remaining = redisTemplate.opsForHash().entries(playersKey);

        if (remaining == null || remaining.isEmpty()) {
            log.info("Room [{}] is now empty after player ({}) disconnected. Cleaning up Redis state.", code, guestId);
            redisTemplate.delete(roomKey);
            redisTemplate.delete(playersKey);
            redisTemplate.delete(readyKey);
            return;
        }

        String hostGuestId = (String) redisTemplate.opsForHash().get(roomKey, "hostGuestId");
        if (guestId.equals(hostGuestId)) {
            // Elect new host
            Map.Entry<Object, Object> nextHost = remaining.entrySet().iterator().next();
            String newHostId = (String) nextHost.getKey();
            String newHostName = ((String) nextHost.getValue()).split("\\|")[0];

            redisTemplate.opsForHash().put(roomKey, "hostGuestId", newHostId);
            redisTemplate.opsForHash().put(roomKey, "hostName", newHostName);
            log.warn("Host '{}' disconnected from room [{}]. Elected new host: '{}' ({})", hostGuestId, code, newHostName, newHostId);
        }

        redisTemplate.opsForHash().put(roomKey, "playerCount", String.valueOf(remaining.size()));
        redisTemplate.expire(roomKey, ROOM_TTL);
        redisTemplate.expire(playersKey, ROOM_TTL);

        log.info("Player ({}) disconnected from room [{}]. Remaining players: {}", guestId, code, remaining.size());
        broadcastPlayers(code);
    }
}
