package com.lecturepulse.app.data.repository;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.data.api.ApiClient;
import com.lecturepulse.app.data.api.ApiErrorParser;
import com.lecturepulse.app.data.model.LectureModels;

import java.util.Collections;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public final class LectureRepository {

    private final ApiClient apiClient;

    public LectureRepository(@NonNull ApiClient apiClient) {
        this.apiClient = apiClient;
    }

    public LiveData<Resource<List<LectureModels.LectureDto>>> listLectures(@Nullable String status) {
        MutableLiveData<Resource<List<LectureModels.LectureDto>>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        apiClient.getService().listLectures(status).enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<LectureModels.LecturesResponse> call,
                                   @NonNull Response<LectureModels.LecturesResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<LectureModels.LectureDto> items = response.body().lectures;
                    live.setValue(Resource.success(items != null ? items : Collections.emptyList()));
                } else {
                    live.setValue(Resource.error(ApiErrorParser.parse(response, "Could not load lectures"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<LectureModels.LecturesResponse> call, @NonNull Throwable t) {
                live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Could not load lectures")));
            }
        });
        return live;
    }

    public LiveData<Resource<LectureModels.LectureDto>> getLecture(@NonNull String lectureId) {
        MutableLiveData<Resource<LectureModels.LectureDto>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        enqueueLecture(apiClient.getService().getLecture(lectureId), live, "Could not load lecture");
        return live;
    }

    public LiveData<Resource<LectureModels.LectureDto>> createLecture(
            @NonNull LectureModels.CreateLectureRequest req) {
        MutableLiveData<Resource<LectureModels.LectureDto>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        enqueueLecture(apiClient.getService().createLecture(req), live, "Could not create lecture");
        return live;
    }

    public LiveData<Resource<LectureModels.LectureDto>> updateLecture(
            @NonNull String lectureId,
            @NonNull LectureModels.UpdateLectureRequest req) {
        MutableLiveData<Resource<LectureModels.LectureDto>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        enqueueLecture(apiClient.getService().updateLecture(lectureId, req), live, "Could not update lecture");
        return live;
    }

    public LiveData<Resource<LectureModels.LectureDto>> startLecture(@NonNull String lectureId) {
        MutableLiveData<Resource<LectureModels.LectureDto>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        enqueueLecture(apiClient.getService().startLecture(lectureId), live, "Could not start lecture");
        return live;
    }

    public LiveData<Resource<LectureModels.LectureDto>> endLecture(@NonNull String lectureId) {
        MutableLiveData<Resource<LectureModels.LectureDto>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        enqueueLecture(apiClient.getService().endLecture(lectureId), live, "Could not end lecture");
        return live;
    }

    public LiveData<Resource<LectureModels.LectureDto>> archiveLecture(@NonNull String lectureId) {
        MutableLiveData<Resource<LectureModels.LectureDto>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        enqueueLecture(apiClient.getService().archiveLecture(lectureId), live, "Could not archive lecture");
        return live;
    }

    public LiveData<Resource<Boolean>> deleteLecture(@NonNull String lectureId) {
        MutableLiveData<Resource<Boolean>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        apiClient.getService().deleteLecture(lectureId).enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<LectureModels.DeleteResponse> call,
                                   @NonNull Response<LectureModels.DeleteResponse> response) {
                if (response.isSuccessful()) {
                    live.setValue(Resource.success(true));
                } else {
                    live.setValue(Resource.error(ApiErrorParser.parse(response, "Could not delete lecture"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<LectureModels.DeleteResponse> call, @NonNull Throwable t) {
                live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Could not delete lecture")));
            }
        });
        return live;
    }

    public LiveData<Resource<LectureModels.JoinLectureResponse>> joinLecture(@NonNull String code) {
        MutableLiveData<Resource<LectureModels.JoinLectureResponse>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        apiClient.getService().joinLecture(new LectureModels.JoinLectureRequest(code))
                .enqueue(new Callback<>() {
                    @Override
                    public void onResponse(@NonNull Call<LectureModels.JoinLectureResponse> call,
                                           @NonNull Response<LectureModels.JoinLectureResponse> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().lecture != null) {
                            live.setValue(Resource.success(response.body()));
                        } else {
                            live.setValue(Resource.error(ApiErrorParser.parse(response, "Could not join lecture"), response.code()));
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<LectureModels.JoinLectureResponse> call, @NonNull Throwable t) {
                        live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Could not join lecture")));
                    }
                });
        return live;
    }

    public LiveData<Resource<List<LectureModels.ParticipantDto>>> listParticipants(@NonNull String lectureId) {
        MutableLiveData<Resource<List<LectureModels.ParticipantDto>>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        apiClient.getService().listParticipants(lectureId).enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<LectureModels.ParticipantsResponse> call,
                                   @NonNull Response<LectureModels.ParticipantsResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<LectureModels.ParticipantDto> list = response.body().participants;
                    live.setValue(Resource.success(list != null ? list : Collections.emptyList()));
                } else {
                    live.setValue(Resource.error(ApiErrorParser.parse(response, "Could not load participants"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<LectureModels.ParticipantsResponse> call, @NonNull Throwable t) {
                live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Could not load participants")));
            }
        });
        return live;
    }

    private void enqueueLecture(@NonNull Call<LectureModels.LectureResponse> call,
                                @NonNull MutableLiveData<Resource<LectureModels.LectureDto>> live,
                                @NonNull String fallback) {
        call.enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<LectureModels.LectureResponse> c,
                                   @NonNull Response<LectureModels.LectureResponse> response) {
                if (response.isSuccessful() && response.body() != null && response.body().lecture != null) {
                    live.setValue(Resource.success(response.body().lecture));
                } else {
                    live.setValue(Resource.error(ApiErrorParser.parse(response, fallback), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<LectureModels.LectureResponse> c, @NonNull Throwable t) {
                live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, fallback)));
            }
        });
    }
}
