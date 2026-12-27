package com.lecturepulse.app.security;

import androidx.annotation.NonNull;

import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Single-fire session expiration broadcaster triggered on HTTP 401 from protected endpoints.
 */
public final class SessionExpiredBus {

    public interface Listener {
        void onSessionExpired();
    }

    private final CopyOnWriteArraySet<Listener> listeners = new CopyOnWriteArraySet<>();
    private final AtomicBoolean dispatched = new AtomicBoolean(false);

    public void addListener(@NonNull Listener listener) {
        listeners.add(listener);
    }

    public void removeListener(@NonNull Listener listener) {
        listeners.remove(listener);
    }

    public void emitExpired() {
        if (dispatched.compareAndSet(false, true)) {
            for (Listener listener : listeners) {
                listener.onSessionExpired();
            }
        }
    }

    public void reset() {
        dispatched.set(false);
    }
}
