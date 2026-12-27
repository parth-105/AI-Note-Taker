package com.lecturepulse.app;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;

import com.lecturepulse.app.core.AppPreferences;
import com.lecturepulse.app.core.FeedbackManager;
import com.lecturepulse.app.data.api.ApiClient;
import com.lecturepulse.app.data.repository.AiNoteRepository;
import com.lecturepulse.app.data.repository.AuthRepository;
import com.lecturepulse.app.data.repository.IntelligenceRepository;
import com.lecturepulse.app.data.repository.LectureRepository;
import com.lecturepulse.app.data.repository.MaterialRepository;
import com.lecturepulse.app.data.repository.ObservationRepository;
import com.lecturepulse.app.data.socket.SocketManager;
import com.lecturepulse.app.security.SecureSessionStore;
import com.lecturepulse.app.security.SessionExpiredBus;
import com.lecturepulse.app.ui.auth.AuthActivity;

public class LecturePulseApp extends Application {

    private static LecturePulseApp instance;

    private AppPreferences preferences;
    private SecureSessionStore sessionStore;
    private SessionExpiredBus expiredBus;
    private FeedbackManager feedbackManager;
    private ApiClient apiClient;
    private SocketManager socketManager;

    private AuthRepository authRepository;
    private LectureRepository lectureRepository;
    private ObservationRepository observationRepository;
    private IntelligenceRepository intelligenceRepository;
    private MaterialRepository materialRepository;
    private AiNoteRepository aiNoteRepository;

    @Nullable
    public static LecturePulseApp getInstance(@NonNull Context context) {
        if (instance != null) {
            return instance;
        }
        Context app = context.getApplicationContext();
        return app instanceof LecturePulseApp ? (LecturePulseApp) app : null;
    }

    @NonNull
    public static LecturePulseApp from(@NonNull Context context) {
        LecturePulseApp app = getInstance(context);
        if (app == null) {
            throw new IllegalStateException("LecturePulseApp not initialized");
        }
        return app;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;

        preferences = new AppPreferences(this);
        AppCompatDelegate.setDefaultNightMode(preferences.getThemeMode());

        sessionStore = new SecureSessionStore(this);
        expiredBus = new SessionExpiredBus();
        feedbackManager = new FeedbackManager(this, preferences);
        apiClient = new ApiClient(preferences, sessionStore, expiredBus);
        socketManager = new SocketManager(preferences, sessionStore, apiClient.getSocketHttpClient());

        authRepository = new AuthRepository(apiClient, sessionStore, expiredBus, socketManager);
        lectureRepository = new LectureRepository(apiClient);
        observationRepository = new ObservationRepository(apiClient);
        intelligenceRepository = new IntelligenceRepository(apiClient);
        materialRepository = new MaterialRepository(apiClient);
        aiNoteRepository = new AiNoteRepository(apiClient);

        Handler main = new Handler(Looper.getMainLooper());
        expiredBus.addListener(() -> main.post(() -> {
            socketManager.disconnect();
            sessionStore.clear();
            Intent intent = new Intent(this, AuthActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            intent.putExtra(AuthActivity.EXTRA_SESSION_EXPIRED, true);
            startActivity(intent);
        }));
    }

    public void applyServerUrlChange(@NonNull String newUrl) {
        preferences.setServerUrl(newUrl);
        apiClient.rebuildIfNeeded();
        socketManager.disconnect();
    }

    public AppPreferences getPreferences() { return preferences; }
    public SecureSessionStore getSessionStore() { return sessionStore; }
    public SessionExpiredBus getExpiredBus() { return expiredBus; }
    public FeedbackManager getFeedbackManager() { return feedbackManager; }
    public ApiClient getApiClient() { return apiClient; }
    public SocketManager getSocketManager() { return socketManager; }

    public AuthRepository getAuthRepository() { return authRepository; }
    public LectureRepository getLectureRepository() { return lectureRepository; }
    public ObservationRepository getObservationRepository() { return observationRepository; }
    public IntelligenceRepository getIntelligenceRepository() { return intelligenceRepository; }
    public MaterialRepository getMaterialRepository() { return materialRepository; }
    public AiNoteRepository getAiNoteRepository() { return aiNoteRepository; }
}
