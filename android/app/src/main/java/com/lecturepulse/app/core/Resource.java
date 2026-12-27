package com.lecturepulse.app.core;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Simple immutable state wrapper for asynchronous repository results delivered via LiveData.
 */
public final class Resource<T> {

    public enum Status {
        LOADING,
        SUCCESS,
        ERROR
    }

    @NonNull
    public final Status status;
    @Nullable
    public final T data;
    @Nullable
    public final String message;
    public final int httpCode;

    private Resource(@NonNull Status status, @Nullable T data, @Nullable String message, int httpCode) {
        this.status = status;
        this.data = data;
        this.message = message;
        this.httpCode = httpCode;
    }

    public static <T> Resource<T> loading(@Nullable T cached) {
        return new Resource<>(Status.LOADING, cached, null, 0);
    }

    public static <T> Resource<T> success(@Nullable T data) {
        return new Resource<>(Status.SUCCESS, data, null, 200);
    }

    public static <T> Resource<T> error(@NonNull String message) {
        return new Resource<>(Status.ERROR, null, message, 0);
    }

    public static <T> Resource<T> error(@NonNull String message, int httpCode) {
        return new Resource<>(Status.ERROR, null, message, httpCode);
    }
}
