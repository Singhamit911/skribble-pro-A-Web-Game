package com.skribblepro.game.controller;

import com.skribblepro.dto.game.GuessRequest;
import com.skribblepro.game.service.GameService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;

import java.util.Map;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GuessControllerTest {

    @Mock
    private GameService gameService;

    @Mock
    private SimpMessageHeaderAccessor accessor;

    private GuessController controller;

    @BeforeEach
    void setUp() {
        controller = new GuessController(gameService);
    }

    @Test
    @DisplayName("handleGuess extracts session identity and delegates to gameService.submitGuess")
    void testHandleGuess() {
        when(accessor.getSessionAttributes()).thenReturn(Map.of(
                "guestId", "player-2",
                "guestName", "Bob",
                "guestColor", "#4ECDC4"
        ));

        controller.handleGuess(new GuessRequest("pizza"), "xk92tz", accessor);

        verify(gameService).submitGuess("xk92tz", "player-2", "Bob", "#4ECDC4", "pizza");
    }
}
