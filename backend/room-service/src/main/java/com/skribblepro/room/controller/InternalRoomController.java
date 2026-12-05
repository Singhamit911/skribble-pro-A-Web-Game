package com.skribblepro.room.controller;

import com.skribblepro.room.service.RoomService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal-only synchronization endpoints called by game-engine to keep PostgreSQL
 * room metadata in sync when WebSocket disconnects or game transitions happen.
 * Not exposed through api-gateway.
 */
@RestController
@RequestMapping("/internal/rooms")
public class InternalRoomController {

    private final RoomService roomService;

    public InternalRoomController(RoomService roomService) {
        this.roomService = roomService;
    }

    @PostMapping("/{roomCode}/status")
    public ResponseEntity<Void> syncStatus(@PathVariable String roomCode,
                                           @RequestParam("status") String status) {
        roomService.syncRoomStatus(roomCode, status);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{roomCode}/sync-connect")
    public ResponseEntity<Void> syncConnect(@PathVariable String roomCode,
                                            @RequestParam("guestId") String guestId,
                                            @RequestParam("name") String name,
                                            @RequestParam(value = "color", defaultValue = "#FF6B6B") String color) {
        roomService.syncPlayerConnected(roomCode, guestId, name, color);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{roomCode}/sync-disconnect")
    public ResponseEntity<Void> syncDisconnect(@PathVariable String roomCode,
                                               @RequestParam("guestId") String guestId,
                                               @RequestParam(value = "newHostGuestId", required = false) String newHostGuestId,
                                               @RequestParam(value = "newHostName", required = false) String newHostName,
                                               @RequestParam(value = "markFinished", defaultValue = "false") boolean markFinished) {
        roomService.syncPlayerDisconnected(roomCode, guestId, newHostGuestId, newHostName, markFinished);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{roomCode}/rehydrate")
    public ResponseEntity<Boolean> rehydrateIfActive(@PathVariable String roomCode) {
        return ResponseEntity.ok(roomService.rehydrateIfActive(roomCode));
    }
}
