package com.skribblepro.game.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Best-effort internal HTTP client to keep room-service PostgreSQL state synchronized
 * with live WebSocket disconnects and game lifecycle transitions.
 */
@Service
public class RoomClientService {

    private static final Logger log = LoggerFactory.getLogger(RoomClientService.class);

    private final RestClient restClient;

    public RoomClientService(@Value("${room-service.url:http://localhost:8081}") String roomServiceUrl) {
        this.restClient = RestClient.builder()
                .baseUrl(roomServiceUrl)
                .build();
    }

    public void updateRoomStatus(String roomCode, String status) {
        if (roomCode == null || roomCode.isBlank() || status == null || status.isBlank()) {
            return;
        }
        try {
            restClient.post()
                    .uri("/internal/rooms/{roomCode}/status?status={status}", roomCode, status)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.warn("Failed to sync room [{}] status '{}' to room-service: {}", roomCode, status, ex.getMessage());
        }
    }

    public void syncPlayerConnected(String roomCode, String guestId, String name, String color) {
        if (roomCode == null || roomCode.isBlank() || guestId == null || guestId.isBlank()) {
            return;
        }
        try {
            restClient.post()
                    .uri("/internal/rooms/{roomCode}/sync-connect?guestId={guestId}&name={name}&color={color}",
                            roomCode, guestId, name, color)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.warn("Failed to sync player connect ({}) in room [{}] to room-service: {}", guestId, roomCode, ex.getMessage());
        }
    }

    public void syncPlayerDisconnected(String roomCode,
                                       String guestId,
                                       String newHostGuestId,
                                       String newHostName,
                                       boolean markFinished) {
        if (roomCode == null || roomCode.isBlank() || guestId == null || guestId.isBlank()) {
            return;
        }
        try {
            restClient.post()
                    .uri(uriBuilder -> {
                        var builder = uriBuilder
                                .path("/internal/rooms/{roomCode}/sync-disconnect")
                                .queryParam("guestId", guestId)
                                .queryParam("markFinished", markFinished);
                        if (newHostGuestId != null && !newHostGuestId.isBlank()) {
                            builder.queryParam("newHostGuestId", newHostGuestId);
                        }
                        if (newHostName != null && !newHostName.isBlank()) {
                            builder.queryParam("newHostName", newHostName);
                        }
                        return builder.build(roomCode);
                    })
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.warn("Failed to sync player disconnect ({}) in room [{}] to room-service: {}", guestId, roomCode, ex.getMessage());
        }
    }

    public boolean rehydrateRoomIfActive(String roomCode) {
        if (roomCode == null || roomCode.isBlank()) {
            return false;
        }
        try {
            Boolean result = restClient.post()
                    .uri("/internal/rooms/{roomCode}/rehydrate", roomCode)
                    .retrieve()
                    .body(Boolean.class);
            return Boolean.TRUE.equals(result);
        } catch (Exception ex) {
            log.warn("Failed to rehydrate room [{}] from room-service: {}", roomCode, ex.getMessage());
            return false;
        }
    }
}
