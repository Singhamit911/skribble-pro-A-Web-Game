package com.skribblepro.dto.room;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RoomPlayerDtoTest {

    @Test
    @DisplayName("4-arg constructor sets ready to false by default")
    void testFourArgConstructor() {
        RoomPlayerDto player = new RoomPlayerDto("guest-123", "Alice", "#FF6B6B", true);

        assertThat(player.guestId()).isEqualTo("guest-123");
        assertThat(player.name()).isEqualTo("Alice");
        assertThat(player.color()).isEqualTo("#FF6B6B");
        assertThat(player.isHost()).isTrue();
        assertThat(player.ready()).isFalse();
    }

    @Test
    @DisplayName("5-arg constructor sets all fields correctly")
    void testFiveArgConstructor() {
        RoomPlayerDto player = new RoomPlayerDto("guest-456", "Bob", "#4ECDC4", false, true);

        assertThat(player.guestId()).isEqualTo("guest-456");
        assertThat(player.name()).isEqualTo("Bob");
        assertThat(player.color()).isEqualTo("#4ECDC4");
        assertThat(player.isHost()).isFalse();
        assertThat(player.ready()).isTrue();
    }
}
