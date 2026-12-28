package com.skribblepro.dto;

public record StrokeEvent(
    double x1,
    double y1,
    double x2,
    double y2,
    String color,
    int brushSize,
    String type // "draw" | "erase" | "clear"
) {
    public static StrokeEvent clear() {
        return new StrokeEvent(0.0, 0.0, 0.0, 0.0, "#000000", 0, "clear");
    }

    public static StrokeEvent draw(double x1, double y1, double x2, double y2, String color, int brushSize) {
        return new StrokeEvent(x1, y1, x2, y2, color, brushSize, "draw");
    }

    public static StrokeEvent erase(double x1, double y1, double x2, double y2, int brushSize) {
        return new StrokeEvent(x1, y1, x2, y2, "#1E293B", brushSize, "erase");
    }

    public static StrokeEvent eraseRect(double x, double y, double width, double height) {
        return new StrokeEvent(x, y, width, height, "#0F172A", 0, "erase_rect");
    }
}
