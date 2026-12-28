package com.skribblepro.game.controller;

import com.skribblepro.dto.game.PowerUpRequest;
import com.skribblepro.dto.game.PowerUpStatusMessage;
import com.skribblepro.game.service.PowerUpService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PowerUpControllerTest {

    @Mock
    private PowerUpService powerUpService;

    @Mock
    private SimpMessageHeaderAccessor accessor;

    private PowerUpController controller;

    @BeforeEach
    void setUp() {
        controller = new PowerUpController(powerUpService);
    }

    @Test
    @DisplayName("handlePowerUp forwards roomCode, guestId, guestName, and type to PowerUpService")
    void testHandlePowerUpSuccess() {
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("guestId", "guesser-1");
        attributes.put("guestName", "Bob");
        when(accessor.getSessionAttributes()).thenReturn(attributes);

        controller.handlePowerUp(new PowerUpRequest("FREEZE"), "xk92tz", accessor);

        verify(powerUpService).usePowerUp("xk92tz", "guesser-1", "Bob", "FREEZE");
    }

    @Test
    @DisplayName("handlePowerUp ignores requests missing session guestId")
    void testHandlePowerUpMissingGuestId() {
        when(accessor.getSessionAttributes()).thenReturn(new HashMap<>());

        controller.handlePowerUp(new PowerUpRequest("ERASE"), "XK92TZ", accessor);

        verifyNoInteractions(powerUpService);
    }

    @Test
    @DisplayName("getPowerUpStatus returns 401 when X-Guest-Id header is missing and 200 OK when valid")
    void testGetPowerUpStatus() {
        assertThatThrownBy(() -> controller.getPowerUpStatus("game-1", null))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Missing X-Guest-Id header");

        PowerUpStatusMessage expected = new PowerUpStatusMessage(false, 2, 2, false, false, 0, 0, 0, 0);
        when(powerUpService.getPlayerStatus("game-1", "guesser-1")).thenReturn(expected);

        ResponseEntity<PowerUpStatusMessage> response = controller.getPowerUpStatus("game-1", "guesser-1");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(expected);
    }
}
