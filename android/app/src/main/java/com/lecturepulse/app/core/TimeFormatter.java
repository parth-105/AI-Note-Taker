package com.lecturepulse.app.core;

import androidx.annotation.Nullable;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Formats ISO-8601 server timestamps and lecture elapsedSec counters cleanly without java.time (API 23 safe).
 */
public final class TimeFormatter {

    private static final String[] ISO_PATTERNS = new String[] {
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
    };

    private TimeFormatter() {
    }

    /**
     * Formats elapsed seconds as MM:SS (or H:MM:SS when >= 1 hour).
     */
    public static String formatElapsed(long totalSeconds) {
        long clamped = Math.max(0L, Math.min(86400L, totalSeconds));
        long hours = clamped / 3600L;
        long minutes = (clamped % 3600L) / 60L;
        long seconds = clamped % 60L;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    /**
     * Computes live elapsed seconds since lecture startTime ISO string, clamped to [0, 86400].
     */
    public static int elapsedSecondsSince(@Nullable String isoStartTime, long nowMillis) {
        long startMillis = parseIsoMillis(isoStartTime);
        if (startMillis <= 0L) {
            return 0;
        }
        long diffSec = (nowMillis - startMillis) / 1000L;
        return (int) Math.max(0L, Math.min(86400L, diffSec));
    }

    public static long parseIsoMillis(@Nullable String iso) {
        if (iso == null || iso.trim().isEmpty()) {
            return -1L;
        }
        String normalized = iso.trim();
        for (String pattern : ISO_PATTERNS) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(pattern, Locale.US);
                sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = sdf.parse(normalized);
                if (d != null) {
                    return d.getTime();
                }
            } catch (ParseException ignored) {
                // try next pattern
            }
        }
        return -1L;
    }

    public static String formatRelativeTime(@Nullable String iso) {
        long millis = parseIsoMillis(iso);
        if (millis <= 0L) {
            return "—";
        }
        long diffSec = (System.currentTimeMillis() - millis) / 1000L;
        if (diffSec < 10) {
            return "just now";
        }
        if (diffSec < 60) {
            return diffSec + "s ago";
        }
        long min = diffSec / 60;
        if (min < 60) {
            return min + "m ago";
        }
        long hrs = min / 60;
        if (hrs < 24) {
            return hrs + "h ago";
        }
        return (hrs / 24) + "d ago";
    }

    public static String formatClockTime(@Nullable String iso) {
        long millis = parseIsoMillis(iso);
        if (millis <= 0L) {
            return "—";
        }
        SimpleDateFormat out = new SimpleDateFormat("HH:mm", Locale.getDefault());
        return out.format(new Date(millis));
    }

    public static String formatShortDate(@Nullable String iso) {
        long millis = parseIsoMillis(iso);
        if (millis <= 0L) {
            return "—";
        }
        SimpleDateFormat out = new SimpleDateFormat("MMM d, HH:mm", Locale.getDefault());
        return out.format(new Date(millis));
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }
}
