package com.alexxxander.alexafk;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.ChatColor;

final class TextUtil {
    private static final Pattern HEX_COLOR_PATTERN = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private static final LegacyComponentSerializer LEGACY_SERIALIZER = LegacyComponentSerializer.builder()
        .character('&')
        .hexColors()
        .useUnusualXRepeatedCharacterHexFormat()
        .build();

    private TextUtil() {
    }

    static String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', normalizeHexColors(text));
    }

    static String plain(String text) {
        return ChatColor.stripColor(color(text));
    }

    static Component component(String text) {
        return LEGACY_SERIALIZER.deserialize(normalizeHexColors(text));
    }

    static String safe(String text) {
        return text == null ? "" : text;
    }

    static String applyPlaceholders(String text, Map<String, String> placeholders) {
        String result = safe(text);
        if (placeholders == null || placeholders.isEmpty()) {
            return result;
        }
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            String key = entry.getKey();
            if (key == null || key.isBlank()) {
                continue;
            }
            result = result.replace(key, safe(entry.getValue()));
        }
        return result;
    }

    private static String normalizeHexColors(String text) {
        String safeText = safe(text);
        Matcher matcher = HEX_COLOR_PATTERN.matcher(safeText);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String hex = matcher.group(1).toUpperCase();
            StringBuilder replacement = new StringBuilder("&x");
            for (char character : hex.toCharArray()) {
                replacement.append('&').append(character);
            }
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(replacement.toString()));
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }
}
