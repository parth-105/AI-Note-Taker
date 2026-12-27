package com.lecturepulse.app.data.repository;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.data.api.ApiClient;
import com.lecturepulse.app.data.api.ApiErrorParser;
import com.lecturepulse.app.data.model.IntelligenceModels;
import com.lecturepulse.app.data.model.LearningGapModels;

import java.util.Collections;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public final class IntelligenceRepository {

    private final ApiClient apiClient;

    public IntelligenceRepository(@NonNull ApiClient apiClient) {
        this.apiClient = apiClient;
    }

    public LiveData<Resource<IntelligenceModels.AnalyticsResponse>> getAnalytics(
            @NonNull String lectureId, int bucketSec) {
        MutableLiveData<Resource<IntelligenceModels.AnalyticsResponse>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        apiClient.getService().getAnalytics(lectureId, bucketSec).enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<IntelligenceModels.AnalyticsResponse> call,
                                   @NonNull Response<IntelligenceModels.AnalyticsResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    live.setValue(Resource.success(response.body()));
                } else {
                    live.setValue(Resource.error(ApiErrorParser.parse(response, "Could not load analytics"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<IntelligenceModels.AnalyticsResponse> call, @NonNull Throwable t) {
                live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Could not load analytics")));
            }
        });
        return live;
    }

    public LiveData<Resource<IntelligenceModels.TimelineResponse>> getTimeline(
            @NonNull String lectureId, int bucketSec) {
        MutableLiveData<Resource<IntelligenceModels.TimelineResponse>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        apiClient.getService().getTimeline(lectureId, bucketSec).enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<IntelligenceModels.TimelineResponse> call,
                                   @NonNull Response<IntelligenceModels.TimelineResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    live.setValue(Resource.success(response.body()));
                } else {
                    live.setValue(Resource.error(ApiErrorParser.parse(response, "Could not load timeline"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<IntelligenceModels.TimelineResponse> call, @NonNull Throwable t) {
                live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Could not load timeline")));
            }
        });
        return live;
    }

    public LiveData<Resource<List<IntelligenceModels.ObservationClusterDto>>> listClusters(
            @NonNull String lectureId) {
        MutableLiveData<Resource<List<IntelligenceModels.ObservationClusterDto>>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        apiClient.getService().listClusters(lectureId).enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<IntelligenceModels.ClustersResponse> call,
                                   @NonNull Response<IntelligenceModels.ClustersResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<IntelligenceModels.ObservationClusterDto> items = response.body().clusters;
                    live.setValue(Resource.success(items != null ? items : Collections.emptyList()));
                } else {
                    live.setValue(Resource.error(ApiErrorParser.parse(response, "Could not load clusters"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<IntelligenceModels.ClustersResponse> call, @NonNull Throwable t) {
                live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Could not load clusters")));
            }
        });
        return live;
    }

    public LiveData<Resource<List<IntelligenceModels.LectureInsightDto>>> listInsights(
            @NonNull String lectureId) {
        MutableLiveData<Resource<List<IntelligenceModels.LectureInsightDto>>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        apiClient.getService().listInsights(lectureId).enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<IntelligenceModels.InsightsResponse> call,
                                   @NonNull Response<IntelligenceModels.InsightsResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<IntelligenceModels.LectureInsightDto> items = response.body().insights;
                    live.setValue(Resource.success(items != null ? items : Collections.emptyList()));
                } else {
                    live.setValue(Resource.error(ApiErrorParser.parse(response, "Could not load alerts"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<IntelligenceModels.InsightsResponse> call, @NonNull Throwable t) {
                live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Could not load alerts")));
            }
        });
        return live;
    }

    public LiveData<Resource<LearningGapModels.LearningGapsResponse>> getLearningGaps(
            @NonNull String studentIdOrMe, @NonNull String lectureId) {
        MutableLiveData<Resource<LearningGapModels.LearningGapsResponse>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        apiClient.getService().getLearningGaps(studentIdOrMe, lectureId).enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<LearningGapModels.LearningGapsResponse> call,
                                   @NonNull Response<LearningGapModels.LearningGapsResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    live.setValue(Resource.success(response.body()));
                } else {
                    live.setValue(Resource.error(ApiErrorParser.parse(response, "Could not load evidence profile"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<LearningGapModels.LearningGapsResponse> call, @NonNull Throwable t) {
                live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Could not load evidence profile")));
            }
        });
        return live;
    }
}
