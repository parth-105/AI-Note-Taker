package com.lecturepulse.app.security;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.Locale;

import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Injects Authorization: Bearer <jwt> strictly for requests matching our backend origin,
 * and fires SessionExpiredBus on 401 for protected endpoints.
 */
public final class AuthInterceptor implements Interceptor {

    public interface OriginProvider {
        @Nullable String getOrigin();
    }

    private final SecureSessionStore sessionStore;
    private final SessionExpiredBus expiredBus;
    private final OriginProvider originProvider;

    public AuthInterceptor(@NonNull SecureSessionStore sessionStore,
                           @NonNull SessionExpiredBus expiredBus,
                           @NonNull OriginProvider originProvider) {
        this.sessionStore = sessionStore;
        this.expiredBus = expiredBus;
        this.originProvider = originProvider;
    }

    @NonNull
    @Override
    public Response intercept(@NonNull Chain chain) throws IOException {
        Request original = chain.request();
        String path = original.url().encodedPath().toLowerCase(Locale.US);
        boolean isPublicAuth = path.endsWith("/api/auth/login")
                || path.endsWith("/api/auth/register")
                || path.startsWith("/health")
                || path.endsWith("/api/ping");

        boolean isSameOrigin = matchesOrigin(original.url(), originProvider.getOrigin());
        String token = sessionStore.getToken();

        Request requestToSend = original;
        if (!isPublicAuth && isSameOrigin && token != null && !token.isEmpty()) {
            requestToSend = original.newBuilder()
                    .header("Authorization", "Bearer " + token)
                    .build();
        }

        Response response = chain.proceed(requestToSend);
        boolean responseFromSameOrigin = matchesOrigin(response.request().url(), originProvider.getOrigin());
        if (response.code() == 401
                && !isPublicAuth
                && isSameOrigin
                && responseFromSameOrigin
                && token != null
                && !token.isEmpty()) {
            expiredBus.emitExpired();
        }
        return response;
    }

    public static boolean matchesOrigin(@NonNull HttpUrl url, @Nullable String origin) {
        if (origin == null || origin.trim().isEmpty()) {
            return false;
        }
        HttpUrl base = HttpUrl.parse(origin);
        if (base == null) {
            return false;
        }
        return url.scheme().equalsIgnoreCase(base.scheme())
                && url.host().equalsIgnoreCase(base.host())
                && url.port() == base.port();
    }
}
