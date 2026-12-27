package com.lecturepulse.app.data.socket;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.lecturepulse.app.core.AppPreferences;
import com.lecturepulse.app.data.model.IntelligenceModels;
import com.lecturepulse.app.data.model.ObservationModels;
import com.lecturepulse.app.security.SecureSessionStore;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.lang.reflect.Type;
import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArraySet;

import io.socket.client.Ack;
import io.socket.client.IO;
import io.socket.client.Socket;
import okhttp3.OkHttpClient;

/**
 * Manages a single authenticated Socket.IO v4-compatible connection using backend JWT auth,
 * exponential reconnection, room join/leave, 20s student heartbeat pings, and typed listeners.
 */
public final class SocketManager {

    public enum ConnectionState {
        DISCONNECTED,
        CONNECTING,
        CONNECTED,
        RECONNECTING
    }

    public interface JoinCallback {
        void onResult(boolean ok, @Nullable String message);
    }

    public interface LectureEventListener {
        default void onLectureStarted(@NonNull String lectureId) {}
        default void onLectureEnded(@NonNull String lectureId) {}
        default void onStudentJoined(@NonNull String lectureId, @NonNull String studentId, @Nullable Boolean isNew) {}
        default void onObservationNew(@NonNull ObservationModels.ObservationDto observation) {}
        default void onClustersUpdated(@NonNull String lectureId, @NonNull List<IntelligenceModels.ObservationClusterDto> clusters) {}
        default void onInsightsNew(@NonNull String lectureId, @NonNull List<IntelligenceModels.LectureInsightDto> insights) {}
        default void onFacultyCounts(@NonNull IntelligenceModels.FacultyCountsDto counts) {}
    }

    private static final long HEARTBEAT_INTERVAL_MS = 20_000L;

    private final AppPreferences prefs;
    private final SecureSessionStore sessionStore;
    private final OkHttpClient socketHttpClient;
    private final Gson gson = new Gson();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final MutableLiveData<ConnectionState> connectionState = new MutableLiveData<>(ConnectionState.DISCONNECTED);
    private final CopyOnWriteArraySet<LectureEventListener> listeners = new CopyOnWriteArraySet<>();

    private Socket socket;
    private String connectedOrigin;
    private String connectedToken;
    private String activeLectureId;
    private boolean studentHeartbeatActive;

    private final Runnable heartbeatTask = new Runnable() {
        @Override
        public void run() {
            if (!studentHeartbeatActive || activeLectureId == null) {
                return;
            }
            if (socket != null && socket.connected()) {
                try {
                    JSONObject obj = new JSONObject();
                    obj.put("lectureId", activeLectureId);
                    socket.emit("participant:ping", obj);
                } catch (JSONException ignored) {
                    // ignore malformed local payload
                }
            }
            mainHandler.postDelayed(this, HEARTBEAT_INTERVAL_MS);
        }
    };

    public SocketManager(@NonNull AppPreferences prefs,
                         @NonNull SecureSessionStore sessionStore,
                         @NonNull OkHttpClient socketHttpClient) {
        this.prefs = prefs;
        this.sessionStore = sessionStore;
        this.socketHttpClient = socketHttpClient;
    }

    public LiveData<ConnectionState> getConnectionState() {
        return connectionState;
    }

    public void addListener(@NonNull LectureEventListener listener) {
        listeners.add(listener);
    }

    public void removeListener(@NonNull LectureEventListener listener) {
        listeners.remove(listener);
    }

    public synchronized void ensureConnected() {
        String token = sessionStore.getToken();
        String origin = prefs.getServerOrigin();
        if (token == null || token.isEmpty()) {
            disconnect();
            return;
        }
        if (socket != null && origin.equals(connectedOrigin) && token.equals(connectedToken)) {
            if (!socket.connected()) {
                connectionState.postValue(ConnectionState.CONNECTING);
                socket.connect();
            }
            return;
        }
        disconnect();

        connectedOrigin = origin;
        connectedToken = token;

        IO.Options options = new IO.Options();
        options.auth = Collections.singletonMap("token", token);
        options.callFactory = socketHttpClient;
        options.webSocketFactory = socketHttpClient;
        options.reconnection = true;
        options.reconnectionAttempts = Integer.MAX_VALUE;
        options.reconnectionDelay = 1000L;
        options.reconnectionDelayMax = 15_000L;
        options.transports = new String[]{"websocket", "polling"};

        try {
            socket = IO.socket(URI.create(origin), options);
            registerHandlers(socket);
            connectionState.postValue(ConnectionState.CONNECTING);
            socket.connect();
        } catch (Exception e) {
            connectionState.postValue(ConnectionState.DISCONNECTED);
        }
    }

    private void registerHandlers(@NonNull Socket s) {
        s.on(Socket.EVENT_CONNECT, args -> {
            connectionState.postValue(ConnectionState.CONNECTED);
            String lectureId = activeLectureId;
            if (lectureId != null) {
                emitJoinRaw(lectureId, null);
            }
        });
        s.on(Socket.EVENT_DISCONNECT, args -> connectionState.postValue(ConnectionState.DISCONNECTED));
        s.on(Socket.EVENT_CONNECT_ERROR, args -> connectionState.postValue(ConnectionState.RECONNECTING));

        s.on("lecture:started", args -> {
            JSONObject obj = firstJson(args);
            if (obj == null) return;
            String lectureId = obj.optString("lectureId", "");
            if (!lectureId.isEmpty()) {
                mainHandler.post(() -> {
                    for (LectureEventListener l : listeners) l.onLectureStarted(lectureId);
                });
            }
        });

        s.on("lecture:ended", args -> {
            JSONObject obj = firstJson(args);
            if (obj == null) return;
            String lectureId = obj.optString("lectureId", "");
            if (!lectureId.isEmpty()) {
                mainHandler.post(() -> {
                    for (LectureEventListener l : listeners) l.onLectureEnded(lectureId);
                });
            }
        });

        s.on("student:joined", args -> {
            JSONObject obj = firstJson(args);
            if (obj == null) return;
            String lectureId = obj.optString("lectureId", "");
            String studentId = obj.optString("studentId", "");
            Boolean isNew = obj.has("isNew") ? obj.optBoolean("isNew") : null;
            if (!lectureId.isEmpty()) {
                mainHandler.post(() -> {
                    for (LectureEventListener l : listeners) l.onStudentJoined(lectureId, studentId, isNew);
                });
            }
        });

        s.on("observation:new", args -> {
            JSONObject obj = firstJson(args);
            if (obj == null) return;
            JSONObject obsJson = obj.optJSONObject("observation");
            if (obsJson == null) return;
            ObservationModels.ObservationDto obs = gson.fromJson(obsJson.toString(), ObservationModels.ObservationDto.class);
            if (obs != null) {
                mainHandler.post(() -> {
                    for (LectureEventListener l : listeners) l.onObservationNew(obs);
                });
            }
        });

        s.on("cluster:updated", args -> {
            JSONObject obj = firstJson(args);
            if (obj == null) return;
            String lectureId = obj.optString("lectureId", "");
            JSONArray arr = obj.optJSONArray("clusters");
            if (arr == null) return;
            Type listType = new TypeToken<List<IntelligenceModels.ObservationClusterDto>>() {}.getType();
            List<IntelligenceModels.ObservationClusterDto> clusters = gson.fromJson(arr.toString(), listType);
            if (clusters != null) {
                mainHandler.post(() -> {
                    for (LectureEventListener l : listeners) l.onClustersUpdated(lectureId, clusters);
                });
            }
        });

        s.on("insight:new", args -> {
            JSONObject obj = firstJson(args);
            if (obj == null) return;
            String lectureId = obj.optString("lectureId", "");
            JSONArray arr = obj.optJSONArray("insights");
            if (arr == null) return;
            Type listType = new TypeToken<List<IntelligenceModels.LectureInsightDto>>() {}.getType();
            List<IntelligenceModels.LectureInsightDto> insights = gson.fromJson(arr.toString(), listType);
            if (insights != null) {
                mainHandler.post(() -> {
                    for (LectureEventListener l : listeners) l.onInsightsNew(lectureId, insights);
                });
            }
        });

        s.on("faculty:counts", args -> {
            JSONObject obj = firstJson(args);
            if (obj == null) return;
            IntelligenceModels.FacultyCountsDto counts = gson.fromJson(obj.toString(), IntelligenceModels.FacultyCountsDto.class);
            if (counts != null) {
                mainHandler.post(() -> {
                    for (LectureEventListener l : listeners) l.onFacultyCounts(counts);
                });
            }
        });
    }

    public synchronized void joinLecture(@NonNull String lectureId,
                                         boolean sendStudentHeartbeat,
                                         @Nullable JoinCallback callback) {
        this.activeLectureId = lectureId;
        this.studentHeartbeatActive = sendStudentHeartbeat;
        ensureConnected();
        emitJoinRaw(lectureId, callback);

        mainHandler.removeCallbacks(heartbeatTask);
        if (sendStudentHeartbeat) {
            mainHandler.postDelayed(heartbeatTask, HEARTBEAT_INTERVAL_MS);
        }
    }

    private void emitJoinRaw(@NonNull String lectureId, @Nullable JoinCallback callback) {
        if (socket == null) {
            if (callback != null) mainHandler.post(() -> callback.onResult(false, "Socket unavailable"));
            return;
        }
        try {
            JSONObject payload = new JSONObject();
            payload.put("lectureId", lectureId);
            socket.emit("lecture:join", payload, (Ack) ackArgs -> {
                if (callback == null) return;
                JSONObject res = firstJson(ackArgs);
                boolean ok = res != null && res.optBoolean("ok", false);
                String msg = res != null ? res.optString("message", null) : null;
                mainHandler.post(() -> callback.onResult(ok, msg));
            });
        } catch (JSONException e) {
            if (callback != null) mainHandler.post(() -> callback.onResult(false, "Invalid lecture ID"));
        }
    }

    public synchronized void leaveLecture(@Nullable String lectureId) {
        mainHandler.removeCallbacks(heartbeatTask);
        studentHeartbeatActive = false;
        String target = lectureId != null ? lectureId : activeLectureId;
        if (target != null && target.equals(activeLectureId)) {
            activeLectureId = null;
        }
        if (socket != null && target != null && socket.connected()) {
            try {
                JSONObject payload = new JSONObject();
                payload.put("lectureId", target);
                socket.emit("lecture:leave", payload);
            } catch (JSONException ignored) {
                // ignore
            }
        }
    }

    public synchronized void disconnect() {
        mainHandler.removeCallbacks(heartbeatTask);
        studentHeartbeatActive = false;
        activeLectureId = null;
        if (socket != null) {
            socket.off();
            socket.disconnect();
            socket.close();
            socket = null;
        }
        connectedOrigin = null;
        connectedToken = null;
        connectionState.postValue(ConnectionState.DISCONNECTED);
    }

    @Nullable
    private static JSONObject firstJson(@Nullable Object[] args) {
        if (args == null || args.length == 0 || args[0] == null) {
            return null;
        }
        if (args[0] instanceof JSONObject) {
            return (JSONObject) args[0];
        }
        if (args[0] instanceof String) {
            try {
                return new JSONObject((String) args[0]);
            } catch (JSONException ignored) {
                return null;
            }
        }
        return null;
    }
}
