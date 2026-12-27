package com.lecturepulse.app.core;

import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * Formats and normalizes LecturePulse session codes matching backend format CLI-XXXX.
 */
public final class SessionCodeFormatter {

    private static final String PREFIX = "CLI-";

    private SessionCodeFormatter() {
    }

    /**
     * Normalizes user-entered 4-char suffix or full code into uppercase "CLI-XXXX".
     */
    public static String normalizeForSubmit(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        String cleaned = raw.trim().toUpperCase(Locale.US).replace(" ", "");
        if (cleaned.isEmpty()) {
            return "";
        }
        if (cleaned.startsWith(PREFIX)) {
            return cleaned;
        }
        if (cleaned.startsWith("CLI")) {
            return PREFIX + cleaned.substring(3).replace("-", "");
        }
        return PREFIX + cleaned.replace("-", "");
    }

    /**
     * Extracts the 4-character suffix if valid, or returns the uppercase raw value.
     */
    public static String suffixOnly(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        String cleaned = raw.trim().toUpperCase(Locale.US).replaceAll("[^A-Z0-9-]", "");
        if (cleaned.startsWith(PREFIX)) {
            return cleaned.substring(PREFIX.length());
        }
        return cleaned.replace("-", "");
    }

    public static boolean isValidCode(@Nullable String normalized) {
        if (normalized == null) {
            return false;
        }
        return normalized.matches("^CLI-[A-Z0-9]{4}$");
    }
}
