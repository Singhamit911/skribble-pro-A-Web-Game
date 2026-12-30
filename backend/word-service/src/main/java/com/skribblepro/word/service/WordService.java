package com.skribblepro.word.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class WordService {

    private static final Logger log = LoggerFactory.getLogger(WordService.class);
    static final String CACHE_KEY_PREFIX = "words:category:";

    private static final Map<String, String> CATEGORY_DISPLAY_NAMES = createDisplayNames();
    private static final Map<String, List<String>> CATEGORY_WORDS = createFallbackWords();

    private final GeminiClient geminiClient;
    private final StringRedisTemplate redisTemplate;
    private final Duration cacheTtl;
    private final int batchSize;

    public WordService() {
        this(null, null, 60, 30);
    }

    @Autowired
    public WordService(GeminiClient geminiClient,
                       StringRedisTemplate redisTemplate,
                       @Value("${word-service.cache.ttl-minutes:60}") int cacheTtlMinutes,
                       @Value("${word-service.cache.batch-size:30}") int batchSize) {
        this.geminiClient = geminiClient;
        this.redisTemplate = redisTemplate;
        this.cacheTtl = Duration.ofMinutes(Math.max(1, cacheTtlMinutes));
        this.batchSize = Math.max(5, Math.min(batchSize, 50));
    }

    public List<String> getAvailableCategories() {
        return List.copyOf(CATEGORY_DISPLAY_NAMES.values());
    }

    public List<String> getWords(String rawCategory, int requestedCount) {
        String key = resolveCategoryKey(rawCategory);
        String displayName = CATEGORY_DISPLAY_NAMES.get(key);
        List<String> fallbackPool = CATEGORY_WORDS.get(key);
        int safeCount = Math.max(1, Math.min(requestedCount, fallbackPool.size()));

        List<String> cached = tryPopFromCache(key, safeCount);
        if (cached.size() >= safeCount) {
            log.debug("CACHE_HIT: popped {} words for category '{}' from Redis", cached.size(), key);
            return cached;
        }

        // Refill Redis queue from Gemini AI when cache is empty or exhausted
        if (geminiClient != null && geminiClient.isConfigured()) {
            List<String> generated = geminiClient.generateWords(displayName, Math.max(batchSize, safeCount));
            if (!generated.isEmpty()) {
                List<String> shuffled = new ArrayList<>(generated);
                Collections.shuffle(shuffled);

                int returnCount = Math.min(safeCount, shuffled.size());
                List<String> selected = new ArrayList<>(shuffled.subList(0, returnCount));
                List<String> remaining = shuffled.subList(returnCount, shuffled.size());

                if (!remaining.isEmpty()) {
                    tryPushToCache(key, remaining);
                }

                // If Gemini returned fewer than safeCount, top up from fallback without caching fallback words
                if (selected.size() < safeCount) {
                    topUpFromFallback(selected, fallbackPool, safeCount);
                }
                log.info("GEMINI_LIVE: serving {} words for category '{}' (cached {} remaining)",
                        selected.size(), key, remaining.size());
                return selected;
            }
        }

        // Graceful fallback to curated static dictionary (never poison 1h Redis cache with fallback words)
        List<String> selected = new ArrayList<>(cached);
        topUpFromFallback(selected, fallbackPool, safeCount);
        log.debug("FALLBACK: serving {} words for category '{}'", selected.size(), key);
        return selected;
    }

    public String normalizeCategory(String rawCategory) {
        return CATEGORY_DISPLAY_NAMES.get(resolveCategoryKey(rawCategory));
    }

    private String resolveCategoryKey(String rawCategory) {
        if (rawCategory == null || rawCategory.isBlank()) {
            return "general";
        }
        String key = rawCategory.trim().toLowerCase(Locale.ROOT);
        return CATEGORY_WORDS.containsKey(key) ? key : "general";
    }

    private List<String> tryPopFromCache(String categoryKey, int count) {
        if (redisTemplate == null) {
            return List.of();
        }
        try {
            ListOperations<String, String> listOps = redisTemplate.opsForList();
            if (listOps == null) {
                return List.of();
            }
            String cacheKey = CACHE_KEY_PREFIX + categoryKey;
            Long size = listOps.size(cacheKey);
            if (size == null || size < count) {
                return List.of();
            }
            List<String> popped = listOps.leftPop(cacheKey, count);
            return (popped != null && !popped.isEmpty()) ? new ArrayList<>(popped) : List.of();
        } catch (Exception ex) {
            log.warn("Redis word cache read failed for category '{}': {}", categoryKey, ex.getMessage());
            return List.of();
        }
    }

    private void tryPushToCache(String categoryKey, List<String> words) {
        if (redisTemplate == null || words == null || words.isEmpty()) {
            return;
        }
        try {
            ListOperations<String, String> listOps = redisTemplate.opsForList();
            if (listOps == null) {
                return;
            }
            String cacheKey = CACHE_KEY_PREFIX + categoryKey;
            listOps.rightPushAll(cacheKey, words);
            redisTemplate.expire(cacheKey, cacheTtl);
        } catch (Exception ex) {
            log.warn("Redis word cache write failed for category '{}': {}", categoryKey, ex.getMessage());
        }
    }

    private void topUpFromFallback(List<String> target, List<String> fallbackPool, int desiredCount) {
        List<String> shuffledFallback = new ArrayList<>(fallbackPool);
        Collections.shuffle(shuffledFallback);
        for (String word : shuffledFallback) {
            if (target.size() >= desiredCount) {
                break;
            }
            if (!target.contains(word)) {
                target.add(word);
            }
        }
    }

    private static Map<String, String> createDisplayNames() {
        Map<String, String> names = new LinkedHashMap<>();
        names.put("general", "General");
        names.put("animals", "Animals");
        names.put("food", "Food");
        names.put("gaming", "Gaming");
        names.put("tech", "Tech");
        names.put("movies", "Movies");
        return Collections.unmodifiableMap(names);
    }

    private static Map<String, List<String>> createFallbackWords() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("general", List.of(
                "umbrella", "telescope", "backpack", "lighthouse", "volcano",
                "compass", "lantern", "pyramid", "bicycle", "anchor",
                "guitar", "tornado", "parachute", "submarine", "castle",
                "rocket", "rainbow", "windmill", "campfire", "bridge",
                "treasure", "camera", "diamond", "clock", "island",
                "snowman", "balloon", "helicopter", "crown", "waterfall"
        ));
        map.put("animals", List.of(
                "elephant", "penguin", "giraffe", "octopus", "kangaroo",
                "dolphin", "flamingo", "hedgehog", "cheetah", "peacock",
                "butterfly", "crocodile", "squirrel", "lobster", "turtle",
                "owl", "panda", "zebra", "rhino", "whale",
                "koala", "chameleon", "camel", "jellyfish", "shark"
        ));
        map.put("food", List.of(
                "pizza", "hamburger", "pancake", "spaghetti", "cupcake",
                "pineapple", "avocado", "croissant", "taco", "popcorn",
                "watermelon", "donut", "sushi", "pretzel", "strawberry",
                "cheese", "burrito", "noodles", "icecream", "banana",
                "cookie", "muffin", "sandwich", "carrot", "cherry"
        ));
        map.put("gaming", List.of(
                "joystick", "headset", "keyboard", "dungeon", "shield",
                "sword", "potion", "dragon", "wizard", "robot",
                "trophy", "pixel", "portal", "chest", "respawn",
                "arcade", "boss", "quest", "console", "avatar",
                "laser", "spaceship", "ninja", "level", "glitch"
        ));
        map.put("tech", List.of(
                "laptop", "router", "satellite", "microchip", "battery",
                "keyboard", "monitor", "smartphone", "drone", "antenna",
                "server", "printer", "camera", "tablet", "earbuds",
                "charger", "firewall", "modem", "browser", "scanner",
                "circuit", "sensor", "speaker", "webcam", "compass"
        ));
        map.put("movies", List.of(
                "popcorn", "projector", "clapperboard", "camera", "ticket",
                "carpet", "oscar", "villain", "pirate", "zombie",
                "vampire", "cowboy", "detective", "spaceship", "monster",
                "wizard", "superhero", "director", "spotlight", "curtain",
                "theater", "trailer", "sequel", "mask", "trophy"
        ));
        return Collections.unmodifiableMap(map);
    }
}
