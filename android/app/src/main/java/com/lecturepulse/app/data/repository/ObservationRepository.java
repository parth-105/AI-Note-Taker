package com.lecturepulse.app.data.repository;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.data.api.ApiClient;
import com.lecturepulse.app.data.api.ApiErrorParser;
import com.lecturepulse.app.data.model.ObservationModels;

import java.io.File;
import java.util.Collections;
import java.util.List;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public final class ObservationRepository {

    private final ApiClient apiClient;

    public ObservationRepository(@NonNull ApiClient apiClient) {
        this.apiClient = apiClient;
    }

    public LiveData<Resource<List<ObservationModels.ObservationDto>>> listObservations(
            @NonNull String lectureId,
            @Nullable String type,
            @Nullable String studentId,
            @Nullable Integer afterSec) {
        MutableLiveData<Resource<List<ObservationModels.ObservationDto>>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        apiClient.getService().listObservations(lectureId, type, studentId, afterSec)
                .enqueue(new Callback<>() {
                    @Override
                    public void onResponse(@NonNull Call<ObservationModels.ObservationsResponse> call,
                                           @NonNull Response<ObservationModels.ObservationsResponse> response) {
                        if (response.isSuccessful() && response.body() != null) {
                            List<ObservationModels.ObservationDto> obs = response.body().observations;
                            live.setValue(Resource.success(obs != null ? obs : Collections.emptyList()));
                        } else {
                            live.setValue(Resource.error(ApiErrorParser.parse(response, "Could not load live feed"), response.code()));
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ObservationModels.ObservationsResponse> call, @NonNull Throwable t) {
                        live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Could not load live feed")));
                    }
                });
        return live;
    }

    public LiveData<Resource<ObservationModels.ObservationSubmitResponse>> submitTextObservation(
            @NonNull String lectureId,
            @NonNull String type,
            @NonNull String text,
            int elapsedSec,
            @NonNull String idempotencyKey) {
        MutableLiveData<Resource<ObservationModels.ObservationSubmitResponse>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        ObservationModels.CreateObservationRequest req = new ObservationModels.CreateObservationRequest(
                lectureId, type, text, Math.max(0, Math.min(86400, elapsedSec)), idempotencyKey);
        apiClient.getService().createObservationJson(req).enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<ObservationModels.ObservationSubmitResponse> call,
                                   @NonNull Response<ObservationModels.ObservationSubmitResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    live.setValue(Resource.success(response.body()));
                } else {
                    live.setValue(Resource.error(ApiErrorParser.parse(response, "Could not post observation"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<ObservationModels.ObservationSubmitResponse> call, @NonNull Throwable t) {
                live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Could not post observation")));
            }
        });
        return live;
    }

    public LiveData<Resource<ObservationModels.ObservationSubmitResponse>> submitImageObservation(
            @NonNull String lectureId,
            @NonNull String type,
            @Nullable String text,
            int elapsedSec,
            @NonNull String idempotencyKey,
            @NonNull File imageFile,
            @NonNull String mimeType) {
        MutableLiveData<Resource<ObservationModels.ObservationSubmitResponse>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));

        MediaType textPlain = MediaType.parse("text/plain");
        RequestBody rbLecture = RequestBody.create(lectureId, textPlain);
        RequestBody rbType = RequestBody.create(type, textPlain);
        RequestBody rbText = RequestBody.create(text != null ? text : "", textPlain);
        RequestBody rbElapsed = RequestBody.create(String.valueOf(Math.max(0, Math.min(86400, elapsedSec))), textPlain);
        RequestBody rbKey = RequestBody.create(idempotencyKey, textPlain);
        RequestBody rbFile = RequestBody.create(imageFile, MediaType.parse(mimeType));
        MultipartBody.Part part = MultipartBody.Part.createFormData("image", imageFile.getName(), rbFile);

        apiClient.getService().createObservationMultipart(rbLecture, rbType, rbText, rbElapsed, rbKey, part)
                .enqueue(new Callback<>() {
                    @Override
                    public void onResponse(@NonNull Call<ObservationModels.ObservationSubmitResponse> call,
                                           @NonNull Response<ObservationModels.ObservationSubmitResponse> response) {
                        if (response.isSuccessful() && response.body() != null) {
                            live.setValue(Resource.success(response.body()));
                        } else {
                            live.setValue(Resource.error(ApiErrorParser.parse(response, "Image upload failed"), response.code()));
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ObservationModels.ObservationSubmitResponse> call, @NonNull Throwable t) {
                        live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Image upload failed")));
                    }
                });
        return live;
    }
}
