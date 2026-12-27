package com.lecturepulse.app.core;

import androidx.annotation.Nullable;

import java.util.regex.Pattern;

/**
 * Client-side input validators aligned with backend Zod schemas.
 */
public final class Validators {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$");

    private static final Pattern OBJECT_ID_PATTERN =
            Pattern.compile("^[0-9a-f]{24}$");

    private Validators() {
    }

    public static boolean isValidEmail(@Nullable String email) {
        return email != null && EMAIL_PATTERN.matcher(email.trim()).matches();
    }

    public static boolean isValidPassword(@Nullable String password) {
        return password != null && password.length() >= 6 && password.length() <= 100;
    }

    public static boolean isValidName(@Nullable String name) {
        if (name == null) {
            return false;
        }
        String t = name.trim();
        return !t.isEmpty() && t.length() <= 100;
    }

    public static boolean isValidObjectId(@Nullable String id) {
        return id != null && OBJECT_ID_PATTERN.matcher(id.trim()).matches();
    }

    public static boolean isValidObservationText(@Nullable String text) {
        return text == null || text.length() <= 500;
    }

    public static boolean isValidQuestion(@Nullable String question) {
        if (question == null) {
            return false;
        }
        String t = question.trim();
        return !t.isEmpty() && t.length() <= 500;
    }

    public static boolean isValidServerUrl(@Nullable String url) {
        if (url == null) {
            return false;
        }
        String t = url.trim();
        return (t.startsWith("http://") || t.startsWith("https://")) && t.length() >= 10;
    }

    public static boolean isValidDoclingUrl(@Nullable String url) {
        if (url == null) {
            return false;
        }
        String t = url.trim();
        if (t.length() < 12) {
            return false;
        }
        boolean isHttps = t.startsWith("https://");
        boolean isLocalHttp = t.startsWith("http://localhost") || t.startsWith("http://127.0.0.1");
        if (!isHttps && !isLocalHttp) {
            return false;
        }
        String schemeStripped = t.substring(t.indexOf("://") + 3);
        int slash = schemeStripped.indexOf('/');
        String hostPort = slash >= 0 ? schemeStripped.substring(0, slash) : schemeStripped;
        return !hostPort.isEmpty() && !hostPort.contains(" ");
    }
}
