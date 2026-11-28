package com.skribblepro.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StrokeEventTest {

    @Test
    @DisplayName("Should create normal draw stroke correctly")
    void testDrawStroke() {
        StrokeEvent stroke = StrokeEvent.draw(0.1, 0.2, 0.3, 0.4, "#FF0000", 8);

        assertThat(stroke.x1()).isEqualTo(0.1);
        assertThat(stroke.y1()).isEqualTo(0.2);
        assertThat(stroke.x2()).isEqualTo(0.3);
        assertThat(stroke.y2()).isEqualTo(0.4);
        assertThat(stroke.color()).isEqualTo("#FF0000");
        assertThat(stroke.brushSize()).isEqualTo(8);
        assertThat(stroke.type()).isEqualTo("draw");
    }

    @Test
    @DisplayName("Should create clear stroke event with zeroed coordinates")
    void testClearStroke() {
        StrokeEvent clear = StrokeEvent.clear();

        assertThat(clear.type()).isEqualTo("clear");
        assertThat(clear.x1()).isEqualTo(0.0);
        assertThat(clear.y1()).isEqualTo(0.0);
    }
}
