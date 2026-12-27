package com.lecturepulse.app.data.repository;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.data.api.ApiClient;
import com.lecturepulse.app.data.api.ApiErrorParser;
import com.lecturepulse.app.data.model.AiNoteModels;

import java.util.Collections;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public final class AiNoteRepository {

    private final ApiClient apiClient;

    public AiNoteRepository(@NonNull ApiClient apiClient) {
        this.apiClient = apiClient;
    }

    public LiveData<Resource<AiNoteModels.AiQueryResponse>> queryAi(@NonNull String lectureId,
                                                                    @NonNull String question) {
        MutableLiveData<Resource<AiNoteModels.AiQueryResponse>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        apiClient.getService().queryAi(new AiNoteModels.AiQueryRequest(lectureId, question.trim()))
                .enqueue(new Callback<>() {
                    @Override
                    public void onResponse(@NonNull Call<AiNoteModels.AiQueryResponse> call,
                                           @NonNull Response<AiNoteModels.AiQueryResponse> response) {
                        if (response.isSuccessful() && response.body() != null) {
                            live.setValue(Resource.success(response.body()));
                        } else {
                            String fallback = response.code() == 503
                                    ? "Lecture AI is disabled on the server."
                                    : response.code() == 429
                                    ? "Too many AI queries. Please pause briefly and try again."
                                    : "AI query failed";
                            live.setValue(Resource.error(ApiErrorParser.parse(response, fallback), response.code()));
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<AiNoteModels.AiQueryResponse> call, @NonNull Throwable t) {
                        live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "AI query failed")));
                    }
                });
        return live;
    }

    public LiveData<Resource<List<AiNoteModels.SynthesizedNoteDto>>> listNotes(@NonNull String lectureId) {
        MutableLiveData<Resource<List<AiNoteModels.SynthesizedNoteDto>>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        apiClient.getService().listNotes(lectureId).enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<AiNoteModels.NotesResponse> call,
                                   @NonNull Response<AiNoteModels.NotesResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<AiNoteModels.SynthesizedNoteDto> list = response.body().notes;
                    live.setValue(Resource.success(list != null ? list : Collections.emptyList()));
                } else {
                    live.setValue(Resource.error(ApiErrorParser.parse(response, "Could not load collective notes"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<AiNoteModels.NotesResponse> call, @NonNull Throwable t) {
                live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Could not load collective notes")));
            }
        });
        return live;
    }

    public LiveData<Resource<AiNoteModels.NoteResponse>> synthesizeNote(@NonNull String lectureId,
                                                                        @Nullable String focusQuestion) {
        MutableLiveData<Resource<AiNoteModels.NoteResponse>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        String cleaned = focusQuestion != null && !focusQuestion.trim().isEmpty() ? focusQuestion.trim() : null;
        // Omit hardcoded maxTokens so backend uses config.groqMaxTokens (2048 default)
        AiNoteModels.SynthesizeNoteRequest req = new AiNoteModels.SynthesizeNoteRequest(cleaned, null);
        apiClient.getService().synthesizeNote(lectureId, req).enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<AiNoteModels.NoteResponse> call,
                                   @NonNull Response<AiNoteModels.NoteResponse> response) {
                if (response.isSuccessful() && response.body() != null && response.body().note != null) {
                    live.setValue(Resource.success(response.body()));
                } else {
                    live.setValue(Resource.error(ApiErrorParser.parse(response, "Note synthesis failed"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<AiNoteModels.NoteResponse> call, @NonNull Throwable t) {
                live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Note synthesis failed")));
            }
        });
        return live;
    }
}
