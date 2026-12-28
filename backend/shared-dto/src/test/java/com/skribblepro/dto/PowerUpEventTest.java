package com.skribblepro.dto;

import com.skribblepro.dto.game.EraseRegion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PowerUpEventTest {

    @Test
    @DisplayName("Should construct Freeze, Erase, Shield, and Hint power-up events cleanly")
    void testPowerUpFactories() {
        PowerUpEvent freeze = PowerUpEvent.freeze("g1", "Bob", "Alice", 3, "Bob froze Alice!");
        assertThat(freeze.type()).isEqualTo("FREEZE");
        assertThat(freeze.duration()).isEqualTo(3);
        assertThat(freeze.strokes()).isEmpty();

        EraseRegion region = new EraseRegion(0.1, 0.2, 0.5, 0.52);
        PowerUpEvent erase = PowerUpEvent.erase("g1", "Bob", "Alice", region, "Erased!");
        assertThat(erase.type()).isEqualTo("ERASE");
        assertThat(erase.region()).isEqualTo(region);

        PowerUpEvent fakeLines = PowerUpEvent.fakeLines("g1", "Bob", "Alice", List.of(
                StrokeEvent.draw(0.1, 0.1, 0.8, 0.8, "#94A3B8", 3)
        ), "Fake lines!");
        assertThat(fakeLines.type()).isEqualTo("FAKE_LINES");
        assertThat(fakeLines.strokes()).hasSize(1);

        PowerUpEvent hint = PowerUpEvent.hint("d1", "Alice", 2, "z", "_ _ z _ _", "Hint!");
        assertThat(hint.type()).isEqualTo("HINT");
        assertThat(hint.index()).isEqualTo(2);
        assertThat(hint.letter()).isEqualTo("z");
        assertThat(hint.blanks()).isEqualTo("_ _ z _ _");
    }
}
