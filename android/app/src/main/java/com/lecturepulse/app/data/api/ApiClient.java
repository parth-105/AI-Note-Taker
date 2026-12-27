package com.lecturepulse.app.data.api;

import androidx.annotation.NonNull;

import com.lecturepulse.app.BuildConfig;
import com.lecturepulse.app.core.AppPreferences;
import com.lecturepulse.app.security.AuthInterceptor;
import com.lecturepulse.app.security.SecureSessionStore;
import com.lecturepulse.app.security.SessionExpiredBus;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/**
 * Manages Retrofit and OkHttp instances with dynamic base URL support for debug LAN testing.
 */
public final class ApiClient {

    private final AppPreferences prefs;
    private final OkHttpClient apiHttpClient;
    private final OkHttpClient socketHttpClient;
    private String currentBaseUrl;
    private ApiService apiService;

    public ApiClient(@NonNull AppPreferences prefs,
                     @NonNull SecureSessionStore sessionStore,
                     @NonNull SessionExpiredBus expiredBus) {
        this.prefs = prefs;

        OkHttpClient.Builder apiBuilder = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(100, TimeUnit.SECONDS)
                .writeTimeout(100, TimeUnit.SECONDS)
                .addInterceptor(new AuthInterceptor(sessionStore, expiredBus, prefs::getServerOrigin));

        if (BuildConfig.DEBUG) {
            HttpLoggingInterceptor logging = new HttpLoggingInterceptor();
            logging.setLevel(HttpLoggingInterceptor.Level.BASIC);
            logging.redactHeader("Authorization");
            apiBuilder.addInterceptor(logging);
        }
        this.apiHttpClient = apiBuilder.build();

        // Dedicated Socket.IO OkHttpClient with long timeouts for polling fallback.
        this.socketHttpClient = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .build();

        rebuildIfNeeded();
    }

    public synchronized ApiService getService() {
        rebuildIfNeeded();
        return apiService;
    }

    public OkHttpClient getApiHttpClient() {
        return apiHttpClient;
    }

    public OkHttpClient getSocketHttpClient() {
        return socketHttpClient;
    }

    public synchronized void rebuildIfNeeded() {
        String target = prefs.getServerUrl();
        if (apiService != null && target.equals(currentBaseUrl)) {
            return;
        }
        currentBaseUrl = target;
        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(target)
                .client(apiHttpClient)
                .addConverterFactory(GsonConverterFactory.create())
                .build();
        apiService = retrofit.create(ApiService.class);
    }

    /**
     * Resolves relative backend media paths (/uploads/images/...) against the active server origin.
     * Leaves absolute http(s) URLs (e.g., Cloudinary) untouched.
     */
    public String resolveMediaUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) {
            return null;
        }
        String trimmed = rawUrl.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        String origin = prefs.getServerOrigin();
        if (trimmed.startsWith("/")) {
            return origin + trimmed;
        }
        return origin + "/" + trimmed;
    }
}
