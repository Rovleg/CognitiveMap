package com.example.demo.service;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public final class Tags {
    private static final Set<String> STOP_WORDS = Set.of(
            "для", "это", "как", "или", "при", "что", "так", "его", "она", "они",
            "все", "без", "над", "под", "через", "чтобы", "нужно", "можно",
            "the", "and", "with"
    );

    private Tags() {
    }

    public static List<String> tokens(String text) {
        String normalized = text.toLowerCase(java.util.Locale.ROOT).replace('ё', 'е');
        return Arrays.stream(normalized.split("[^\\p{L}\\p{N}]+"))
                .filter(token -> token.length() > 2 && !STOP_WORDS.contains(token))
                .toList();
    }

    public static List<String> keywords(String text) {
        Map<String, Long> counts = tokens(text).stream()
                .collect(Collectors.groupingBy(token -> token, Collectors.counting()));
        return counts.keySet().stream()
                .sorted(Comparator.<String>comparingLong(counts::get).reversed().thenComparing(token -> token))
                .limit(5)
                .toList();
    }
}