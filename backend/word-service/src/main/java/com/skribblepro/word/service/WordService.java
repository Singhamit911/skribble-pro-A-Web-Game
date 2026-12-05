package com.skribblepro.word.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Service
public class WordService {

    private static final Logger log = LoggerFactory.getLogger(WordService.class);

    private static final Map<String, List<String>> CATEGORY_WORDS = Map.of(
            "general", List.of(
                    "umbrella", "telescope", "backpack", "lighthouse", "volcano",
                    "compass", "lantern", "pyramid", "bicycle", "anchor",
                    "guitar", "tornado", "parachute", "submarine", "castle",
                    "rocket", "rainbow", "windmill", "campfire", "bridge",
                    "treasure", "camera", "diamond", "clock", "island",
                    "snowman", "balloon", "helicopter", "crown", "waterfall"
            ),
            "animals", List.of(
                    "elephant", "penguin", "giraffe", "octopus", "kangaroo",
                    "dolphin", "flamingo", "hedgehog", "cheetah", "peacock",
                    "butterfly", "crocodile", "squirrel", "lobster", "turtle",
                    "owl", "panda", "zebra", "rhino", "whale",
                    "koala", "chameleon", "camel", "jellyfish", "shark"
            ),
            "food", List.of(
                    "pizza", "hamburger", "pancake", "spaghetti", "cupcake",
                    "pineapple", "avocado", "croissant", "taco", "popcorn",
                    "watermelon", "donut", "sushi", "pretzel", "strawberry",
                    "cheese", "burrito", "noodles", "icecream", "banana",
                    "cookie", "muffin", "sandwich", "carrot", "cherry"
            ),
            "gaming", List.of(
                    "joystick", "headset", "keyboard", "dungeon", "shield",
                    "sword", "potion", "dragon", "wizard", "robot",
                    "trophy", "pixel", "portal", "chest", "respawn",
                    "arcade", "boss", "quest", "console", "avatar",
                    "laser", "spaceship", "ninja", "level", "glitch"
            )
    );

    public List<String> getWords(String rawCategory, int requestedCount) {
        String key = (rawCategory == null || rawCategory.isBlank())
                ? "general"
                : rawCategory.trim().toLowerCase();

        List<String> pool = CATEGORY_WORDS.getOrDefault(key, CATEGORY_WORDS.get("general"));
        int safeCount = Math.max(1, Math.min(requestedCount, pool.size()));

        List<String> mutablePool = new ArrayList<>(pool);
        Collections.shuffle(mutablePool);
        List<String> selected = new ArrayList<>(mutablePool.subList(0, safeCount));

        log.debug("Selected {} words for category '{}': {}", safeCount, key, selected);
        return selected;
    }

    public String normalizeCategory(String rawCategory) {
        if (rawCategory == null || rawCategory.isBlank()) {
            return "General";
        }
        String trimmed = rawCategory.trim();
        return CATEGORY_WORDS.containsKey(trimmed.toLowerCase()) ? trimmed : "General";
    }
}
