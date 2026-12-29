package com.alexxxander.alexafk;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class DurationParser {
    private static final Pattern PART_PATTERN = Pattern.compile("(\\d+)\\s*([a-zA-Z]+)");

    private DurationParser() {
    }

    static long parseToSeconds(String input) {
        String normalized = normalize(input);
        if (normalized.isEmpty()) {
            return -1L;
        }

        Matcher matcher = PART_PATTERN.matcher(normalized);
        long totalSeconds = 0L;
        int matchedChars = 0;
        while (matcher.find()) {
            long amount = Long.parseLong(matcher.group(1));
            long multiplier = unitToSeconds(matcher.group(2));
            if (multiplier <= 0L) {
                return -1L;
            }
            totalSeconds += amount * multiplier;
            matchedChars += matcher.group(0).length();
        }

        String collapsed = normalized.replace(" ", "");
        if (totalSeconds <= 0L || matchedChars == 0 || matchedChars != collapsed.length()) {
            return -1L;
        }
        return totalSeconds;
    }

    private static String normalize(String input) {
        if (input == null) {
            return "";
        }
        return input
            .trim()
            .toLowerCase(Locale.ROOT)
            .replaceAll("\\s+", " ")
            .replace(" and ", " ")
            .replace(",", " ")
            .replaceAll("(?<=\\d)(?=[a-zA-Z])", " ")
            .replaceAll("(?<=[a-zA-Z])(?=\\d)", " ")
            .replaceAll("\\s+", "");
    }

    private static long unitToSeconds(String rawUnit) {
        String unit = rawUnit.toLowerCase(Locale.ROOT);
        return switch (unit) {
            case "d", "day", "days" -> 86400L;
            case "h", "hr", "hrs", "hour", "hours" -> 3600L;
            case "m", "min", "mins", "minute", "minutes" -> 60L;
            case "s", "sec", "secs", "second", "seconds" -> 1L;
            default -> -1L;
        };
    }
}
