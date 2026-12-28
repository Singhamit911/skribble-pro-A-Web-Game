package com.skribblepro.game.controller;

import com.skribblepro.dto.game.PowerUpRequest;
import com.skribblepro.dto.game.PowerUpStatusMessage;
import com.skribblepro.game.service.PowerUpService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@Controller
public class PowerUpController {

    private static final Logger log = LoggerFactory.getLogger(PowerUpController.class);

    private final PowerUpService powerUpService;

    public PowerUpController(PowerUpService powerUpService) {
        this.powerUpService = powerUpService;
    }

    @MessageMapping("/room/{roomCode}/power-up")
    public void handlePowerUp(@Payload PowerUpRequest request,
                              @DestinationVariable String roomCode,
                              SimpMessageHeaderAccessor accessor) {
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes == null || request == null || request.type() == null || request.type().isBlank()) {
            return;
        }

        String guestId = (String) sessionAttributes.get("guestId");
        String guestName = (String) sessionAttributes.get("guestName");
        if (guestId == null || guestId.isBlank()) {
            log.warn("Power-up rejected for room [{}]: missing guestId", roomCode);
            return;
        }

        log.debug("Received power-up '{}' in room [{}] from '{}' ({})",
                request.type(), roomCode, guestName, guestId);
        powerUpService.usePowerUp(roomCode, guestId, guestName, request.type());
    }

    @GetMapping("/games/{gameId}/power-ups")
    public ResponseEntity<PowerUpStatusMessage> getPowerUpStatus(
            @PathVariable String gameId,
            @RequestHeader(value = "X-Guest-Id", required = false) String guestId) {
        if (guestId == null || guestId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing X-Guest-Id header");
        }
        return ResponseEntity.ok(powerUpService.getPlayerStatus(gameId, guestId));
    }
}
