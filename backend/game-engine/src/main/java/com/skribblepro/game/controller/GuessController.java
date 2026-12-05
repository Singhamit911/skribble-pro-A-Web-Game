package com.skribblepro.game.controller;

import com.skribblepro.dto.game.GuessRequest;
import com.skribblepro.game.service.GameService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.stereotype.Controller;

import java.util.Map;

@Controller
public class GuessController {

    private static final Logger log = LoggerFactory.getLogger(GuessController.class);

    private final GameService gameService;

    public GuessController(GameService gameService) {
        this.gameService = gameService;
    }

    @MessageMapping("/room/{roomCode}/guess")
    public void handleGuess(@Payload GuessRequest request,
                            @DestinationVariable String roomCode,
                            SimpMessageHeaderAccessor accessor) {
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes == null || request == null || request.guess() == null || request.guess().isBlank()) {
            return;
        }

        String guestId = (String) sessionAttributes.get("guestId");
        String guestName = (String) sessionAttributes.get("guestName");
        String guestColor = (String) sessionAttributes.getOrDefault("guestColor", "#4ECDC4");

        if (guestId == null || guestId.isBlank()) {
            log.warn("Guess rejected for room [{}]: missing guestId", roomCode);
            return;
        }

        log.debug("Received guess in room [{}] from '{}' ({})", roomCode, guestName, guestId);
        gameService.submitGuess(roomCode, guestId, guestName, guestColor, request.guess());
    }
}
