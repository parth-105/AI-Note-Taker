package com.lecturepulse.app.data.repository;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.data.api.ApiClient;
import com.lecturepulse.app.data.api.ApiErrorParser;
import com.lecturepulse.app.data.model.AuthModels;
import com.lecturepulse.app.data.model.HealthModels;
import com.lecturepulse.app.data.socket.SocketManager;
import com.lecturepulse.app.security.SecureSessionStore;
import com.lecturepulse.app.security.SessionExpiredBus;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public final class AuthRepository {

    private final ApiClient apiClient;
    private final SecureSessionStore sessionStore;
    private final SessionExpiredBus expiredBus;
    private final SocketManager socketManager;

    public AuthRepository(@NonNull ApiClient apiClient,
                          @NonNull SecureSessionStore sessionStore,
                          @NonNull SessionExpiredBus expiredBus,
                          @NonNull SocketManager socketManager) {
        this.apiClient = apiClient;
        this.sessionStore = sessionStore;
        this.expiredBus = expiredBus;
        this.socketManager = socketManager;
    }

    public LiveData<Resource<AuthModels.AuthResponse>> login(@NonNull String email, @NonNull String password) {
        MutableLiveData<Resource<AuthModels.AuthResponse>> result = new MutableLiveData<>();
        result.setValue(Resource.loading(null));
        apiClient.getService().login(new AuthModels.LoginRequest(email.trim(), password))
                .enqueue(new Callback<>() {
                    @Override
                    public void onResponse(@NonNull Call<AuthModels.AuthResponse> call,
                                           @NonNull Response<AuthModels.AuthResponse> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().user != null) {
                            AuthModels.AuthResponse body = response.body();
                            persist(body);
                            result.setValue(Resource.success(body));
                        } else {
                            result.setValue(Resource.error(ApiErrorParser.parse(response, "Sign in failed"), response.code()));
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<AuthModels.AuthResponse> call, @NonNull Throwable t) {
                        result.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Sign in failed")));
                    }
                });
        return result;
    }

    public LiveData<Resource<AuthModels.AuthResponse>> register(@NonNull String name,
                                                                @NonNull String email,
                                                                @NonNull String password,
                                                                @NonNull String role) {
        MutableLiveData<Resource<AuthModels.AuthResponse>> result = new MutableLiveData<>();
        result.setValue(Resource.loading(null));
        apiClient.getService().register(new AuthModels.RegisterRequest(name.trim(), email.trim(), password, role))
                .enqueue(new Callback<>() {
                    @Override
                    public void onResponse(@NonNull Call<AuthModels.AuthResponse> call,
                                           @NonNull Response<AuthModels.AuthResponse> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().user != null) {
                            AuthModels.AuthResponse body = response.body();
                            persist(body);
                            result.setValue(Resource.success(body));
                        } else {
                            result.setValue(Resource.error(ApiErrorParser.parse(response, "Registration failed"), response.code()));
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<AuthModels.AuthResponse> call, @NonNull Throwable t) {
                        result.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Registration failed")));
                    }
                });
        return result;
    }

    public LiveData<Resource<AuthModels.UserDto>> fetchMe() {
        MutableLiveData<Resource<AuthModels.UserDto>> result = new MutableLiveData<>();
        result.setValue(Resource.loading(null));
        apiClient.getService().me().enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<AuthModels.UserDto> call,
                                   @NonNull Response<AuthModels.UserDto> response) {
                if (response.isSuccessful() && response.body() != null) {
                    AuthModels.UserDto u = response.body();
                    sessionStore.updateProfile(
                            nullSafe(u.id), nullSafe(u.name), nullSafe(u.email), nullSafe(u.role));
                    result.setValue(Resource.success(u));
                } else {
                    result.setValue(Resource.error(ApiErrorParser.parse(response, "Failed to verify session"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<AuthModels.UserDto> call, @NonNull Throwable t) {
                result.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Unable to reach server")));
            }
        });
        return result;
    }

    public LiveData<Resource<HealthModels.HealthReadyResponse>> checkHealthReady() {
        MutableLiveData<Resource<HealthModels.HealthReadyResponse>> result = new MutableLiveData<>();
        result.setValue(Resource.loading(null));
        apiClient.getService().healthReady().enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<HealthModels.HealthReadyResponse> call,
                                   @NonNull Response<HealthModels.HealthReadyResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    result.setValue(Resource.success(response.body()));
                } else {
                    result.setValue(Resource.error(ApiErrorParser.parse(response, "Server not ready"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<HealthModels.HealthReadyResponse> call, @NonNull Throwable t) {
                result.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Connection failed")));
            }
        });
        return result;
    }

    public LiveData<Resource<HealthModels.DoclingStatusResponse>> fetchDoclingStatus() {
        MutableLiveData<Resource<HealthModels.DoclingStatusResponse>> result = new MutableLiveData<>();
        result.setValue(Resource.loading(null));
        apiClient.getService().getDoclingStatus().enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<HealthModels.DoclingStatusResponse> call,
                                   @NonNull Response<HealthModels.DoclingStatusResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    result.setValue(Resource.success(response.body()));
                } else {
                    result.setValue(Resource.error(ApiErrorParser.parse(response, "Failed to check Docling status"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<HealthModels.DoclingStatusResponse> call, @NonNull Throwable t) {
                result.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Connection failed")));
            }
        });
        return result;
    }

    public LiveData<Resource<HealthModels.DoclingUrlResponse>> updateDoclingUrl(@NonNull String url) {
        MutableLiveData<Resource<HealthModels.DoclingUrlResponse>> result = new MutableLiveData<>();
        result.setValue(Resource.loading(null));
        apiClient.getService().updateDoclingUrl(new HealthModels.DoclingUrlRequest(url.trim()))
                .enqueue(new Callback<>() {
                    @Override
                    public void onResponse(@NonNull Call<HealthModels.DoclingUrlResponse> call,
                                           @NonNull Response<HealthModels.DoclingUrlResponse> response) {
                        if (response.isSuccessful() && response.body() != null) {
                            result.setValue(Resource.success(response.body()));
                        } else {
                            result.setValue(Resource.error(ApiErrorParser.parse(response, "Failed to update Docling URL"), response.code()));
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<HealthModels.DoclingUrlResponse> call, @NonNull Throwable t) {
                        result.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Connection failed")));
                    }
                });
        return result;
    }

    public LiveData<Resource<HealthModels.DoclingUrlResponse>> clearDoclingUrl() {
        MutableLiveData<Resource<HealthModels.DoclingUrlResponse>> result = new MutableLiveData<>();
        result.setValue(Resource.loading(null));
        apiClient.getService().clearDoclingUrl().enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<HealthModels.DoclingUrlResponse> call,
                                   @NonNull Response<HealthModels.DoclingUrlResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    result.setValue(Resource.success(response.body()));
                } else {
                    result.setValue(Resource.error(ApiErrorParser.parse(response, "Failed to clear Docling URL"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<HealthModels.DoclingUrlResponse> call, @NonNull Throwable t) {
                result.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Connection failed")));
            }
        });
        return result;
    }

    public void logout() {
        socketManager.disconnect();
        sessionStore.clear();
        expiredBus.reset();
    }

    private void persist(@NonNull AuthModels.AuthResponse body) {
        AuthModels.UserDto u = body.user;
        sessionStore.saveSession(
                nullSafe(body.token), nullSafe(u.id), nullSafe(u.name), nullSafe(u.email), nullSafe(u.role));
        expiredBus.reset();
    }

    private static String nullSafe(String s) {
        return s != null ? s : "";
    }
}
