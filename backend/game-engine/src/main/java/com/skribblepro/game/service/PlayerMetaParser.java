package com.skribblepro.game.service;

final class PlayerMetaParser {

    private static final String DEFAULT_COLOR = "#FF6B6B";

    private PlayerMetaParser() {}

    static ParsedPlayer parse(String rawValue, String defaultName, String defaultColor) {
        String fallbackName = (defaultName != null && !defaultName.isBlank()) ? defaultName : "Player";
        String fallbackColor = (defaultColor != null && !defaultColor.isBlank()) ? defaultColor : DEFAULT_COLOR;
        if (rawValue == null || rawValue.isBlank()) {
            return new ParsedPlayer(fallbackName, fallbackColor);
        }
        int sep = rawValue.lastIndexOf('|');
        if (sep < 0) {
            return new ParsedPlayer(rawValue, fallbackColor);
        }
        String name = sep > 0 ? rawValue.substring(0, sep) : fallbackName;
        String color = sep + 1 < rawValue.length() ? rawValue.substring(sep + 1) : fallbackColor;
        return new ParsedPlayer(
                name.isBlank() ? fallbackName : name,
                color.isBlank() ? fallbackColor : color
        );
    }

    record ParsedPlayer(String name, String color) {}
}
