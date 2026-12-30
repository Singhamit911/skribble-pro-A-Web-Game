package com.skribblepro.word.controller;

import com.skribblepro.dto.word.WordListResponse;
import com.skribblepro.word.service.WordService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/words")
public class WordController {

    private static final Logger log = LoggerFactory.getLogger(WordController.class);

    private final WordService wordService;

    public WordController(WordService wordService) {
        this.wordService = wordService;
    }

    @GetMapping
    public ResponseEntity<WordListResponse> getWords(
            @RequestParam(defaultValue = "General") String category,
            @RequestParam(defaultValue = "3") int count) {

        String resolvedCategory = wordService.normalizeCategory(category);
        List<String> words = wordService.getWords(resolvedCategory, count);
        log.info("REST GET /words: category='{}', count={}", resolvedCategory, words.size());

        return ResponseEntity.ok(new WordListResponse(resolvedCategory, words));
    }

    @GetMapping("/categories")
    public ResponseEntity<List<String>> getCategories() {
        return ResponseEntity.ok(wordService.getAvailableCategories());
    }
}
