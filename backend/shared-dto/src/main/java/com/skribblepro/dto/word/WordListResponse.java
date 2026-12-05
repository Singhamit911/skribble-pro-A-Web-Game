package com.skribblepro.dto.word;

import java.util.List;

public record WordListResponse(
    String category,
    List<String> words
) {}
