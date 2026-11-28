package com.skribblepro.game.websocket;

import com.skribblepro.game.service.PresenceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class WebSocketEventListenerTest {

    @Mock
    private PresenceService presenceService;

    private WebSocketEventListener listener;

    @BeforeEach
    void setUp() {
        listener = new WebSocketEventListener(presenceService);
    }

    @Test
    @DisplayName("Should populate roomCode when absent from session attributes on subscribe")
    void testSubscribePopulatesMissingRoomCode() {
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("guestId", "guest-1");
        attributes.put("guestName", "Alice");
        attributes.put("guestColor", "#FF6B6B");

        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/room/xk92tz/players");
        accessor.setSessionAttributes(attributes);

        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        listener.handleSessionSubscribe(new SessionSubscribeEvent(this, message));

        assertThat(attributes.get("roomCode")).isEqualTo("XK92TZ");
        verify(presenceService).handlePlayerConnected("xk92tz", "guest-1", "Alice", "#FF6B6B");
    }

    @Test
    @DisplayName("Should preserve existing roomCode in session attributes instead of overwriting on subscribe")
    void testSubscribeDoesNotOverwriteExistingRoomCode() {
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("roomCode", "ORIG99");
        attributes.put("guestId", "guest-1");
        attributes.put("guestName", "Alice");

        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/room/other1/players");
        accessor.setSessionAttributes(attributes);

        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        listener.handleSessionSubscribe(new SessionSubscribeEvent(this, message));

        assertThat(attributes.get("roomCode")).isEqualTo("ORIG99");
    }
}
