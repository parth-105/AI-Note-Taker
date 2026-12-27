package com.lecturepulse.app.core;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDelegate;

import com.lecturepulse.app.BuildConfig;

/**
 * Non-sensitive user preferences (theme mode, audio/haptic toggles, debug server override).
 * Credentials and JWTs are NEVER stored here — use SecureSessionStore (Tink + Keystore).
 */
public final class AppPreferences {

    private static final String PREFS_NAME = "lecturepulse_prefs";
    private static final String KEY_THEME_MODE = "theme_mode";
    private static final String KEY_SOUND_ENABLED = "sound_enabled";
    private static final String KEY_HAPTICS_ENABLED = "haptics_enabled";
    private static final String KEY_SERVER_URL = "debug_server_url";

    private final SharedPreferences prefs;

    public AppPreferences(@NonNull Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public int getThemeMode() {
        return prefs.getInt(KEY_THEME_MODE, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
    }

    public void setThemeMode(int mode) {
        prefs.edit().putInt(KEY_THEME_MODE, mode).apply();
        AppCompatDelegate.setDefaultNightMode(mode);
    }

    public boolean isSoundEnabled() {
        return prefs.getBoolean(KEY_SOUND_ENABLED, true);
    }

    public void setSoundEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply();
    }

    public boolean isHapticsEnabled() {
        return prefs.getBoolean(KEY_HAPTICS_ENABLED, true);
    }

    public void setHapticsEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_HAPTICS_ENABLED, enabled).apply();
    }

    @NonNull
    public String getServerUrl() {
        if (!BuildConfig.ALLOW_SERVER_OVERRIDE) {
            return normalizeBaseUrl(BuildConfig.API_BASE_URL);
        }
        String stored = prefs.getString(KEY_SERVER_URL, BuildConfig.API_BASE_URL);
        return normalizeBaseUrl(stored == null || stored.trim().isEmpty() ? BuildConfig.API_BASE_URL : stored);
    }

    public void setServerUrl(@NonNull String url) {
        if (!BuildConfig.ALLOW_SERVER_OVERRIDE) {
            return;
        }
        prefs.edit().putString(KEY_SERVER_URL, normalizeBaseUrl(url)).apply();
    }

    @NonNull
    public static String normalizeBaseUrl(@NonNull String raw) {
        String trimmed = raw.trim();
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            trimmed = "http://" + trimmed;
        }
        if (!trimmed.endsWith("/")) {
            trimmed = trimmed + "/";
        }
        return trimmed;
    }

    /**
     * Returns base URL without trailing slash for Socket.IO and relative path resolution.
     */
    @NonNull
    public String getServerOrigin() {
        String base = getServerUrl();
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }
}
