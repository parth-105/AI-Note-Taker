package com.lecturepulse.app.data.api;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.lecturepulse.app.data.model.HealthModels;

import java.util.List;
import java.util.Map;

import okhttp3.ResponseBody;
import retrofit2.Response;

/**
 * Extracts user-friendly error messages matching backend errorHandler.js JSON format.
 */
public final class ApiErrorParser {

    private static final Gson GSON = new Gson();

    private ApiErrorParser() {
    }

    @NonNull
    public static String parse(@NonNull Response<?> response, @NonNull String fallback) {
        try {
            ResponseBody body = response.errorBody();
            if (body != null) {
                String raw = body.string();
                HealthModels.ApiErrorResponse parsed =
                        GSON.fromJson(raw, HealthModels.ApiErrorResponse.class);
                if (parsed != null) {
                    String fieldMsg = firstFieldError(parsed.details);
                    if (fieldMsg != null) {
                        return fieldMsg;
                    }
                    if (parsed.message != null && !parsed.message.trim().isEmpty()) {
                        return parsed.message;
                    }
                }
            }
        } catch (Exception ignored) {
            // fall through to HTTP code message
        }
        if (response.code() == 401) {
            return "Session expired. Please sign in again.";
        }
        if (response.code() == 429) {
            return "Too many requests. Please wait a moment and try again.";
        }
        if (response.code() == 503) {
            return "Service temporarily unavailable.";
        }
        return fallback + " (" + response.code() + ")";
    }

    @Nullable
    private static String firstFieldError(@Nullable HealthModels.ApiErrorDetails details) {
        if (details == null) {
            return null;
        }
        if (details.fieldErrors != null) {
            for (Map.Entry<String, List<String>> entry : details.fieldErrors.entrySet()) {
                List<String> errs = entry.getValue();
                if (errs != null && !errs.isEmpty() && errs.get(0) != null) {
                    return entry.getKey() + ": " + errs.get(0);
                }
            }
        }
        if (details.formErrors != null && !details.formErrors.isEmpty()) {
            return details.formErrors.get(0);
        }
        return null;
    }

    @NonNull
    public static String parseThrowable(@Nullable Throwable t, @NonNull String fallback) {
        if (t == null || t.getMessage() == null || t.getMessage().trim().isEmpty()) {
            return fallback;
        }
        String msg = t.getMessage();
        if (msg.contains("Failed to connect") || msg.contains("Connection refused")) {
            return "Cannot reach server. Check your network and server URL in Settings.";
        }
        if (msg.contains("timeout") || msg.contains("SocketTimeoutException")) {
            return "Server took too long to respond. Please retry.";
        }
        return fallback;
    }
}
