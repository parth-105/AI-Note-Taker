package com.lecturepulse.app.data.api;

import com.lecturepulse.app.data.model.AiNoteModels;
import com.lecturepulse.app.data.model.AuthModels;
import com.lecturepulse.app.data.model.HealthModels;
import com.lecturepulse.app.data.model.IntelligenceModels;
import com.lecturepulse.app.data.model.LearningGapModels;
import com.lecturepulse.app.data.model.LectureModels;
import com.lecturepulse.app.data.model.MaterialModels;
import com.lecturepulse.app.data.model.ObservationModels;

import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.Multipart;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import retrofit2.http.PUT;
import retrofit2.http.Part;
import retrofit2.http.Path;
import retrofit2.http.Query;
import retrofit2.http.Streaming;

/**
 * Retrofit contract covering every active REST route in backend/src/routes.
 */
public interface ApiService {

    // Health
    @GET("health/ready")
    Call<HealthModels.HealthReadyResponse> healthReady();

    // System (Faculty JWT — dynamic IBM Docling Cloudflare tunnel URL)
    @GET("api/system/docling-status")
    Call<HealthModels.DoclingStatusResponse> getDoclingStatus();

    @PUT("api/system/docling-url")
    Call<HealthModels.DoclingUrlResponse> updateDoclingUrl(@Body HealthModels.DoclingUrlRequest request);

    @DELETE("api/system/docling-url")
    Call<HealthModels.DoclingUrlResponse> clearDoclingUrl();

    // Auth (Email + Password + JWT only)
    @POST("api/auth/register")
    Call<AuthModels.AuthResponse> register(@Body AuthModels.RegisterRequest request);

    @POST("api/auth/login")
    Call<AuthModels.AuthResponse> login(@Body AuthModels.LoginRequest request);

    @GET("api/auth/me")
    Call<AuthModels.UserDto> me();

    // Lectures
    @POST("api/lectures")
    Call<LectureModels.LectureResponse> createLecture(@Body LectureModels.CreateLectureRequest request);

    @GET("api/lectures")
    Call<LectureModels.LecturesResponse> listLectures(@Query("status") String status);

    @POST("api/lectures/join")
    Call<LectureModels.JoinLectureResponse> joinLecture(@Body LectureModels.JoinLectureRequest request);

    @GET("api/lectures/{id}")
    Call<LectureModels.LectureResponse> getLecture(@Path("id") String lectureId);

    @PATCH("api/lectures/{id}")
    Call<LectureModels.LectureResponse> updateLecture(@Path("id") String lectureId,
                                                      @Body LectureModels.UpdateLectureRequest request);

    @DELETE("api/lectures/{id}")
    Call<LectureModels.DeleteResponse> deleteLecture(@Path("id") String lectureId);

    @POST("api/lectures/{id}/start")
    Call<LectureModels.LectureResponse> startLecture(@Path("id") String lectureId);

    @POST("api/lectures/{id}/end")
    Call<LectureModels.LectureResponse> endLecture(@Path("id") String lectureId);

    @POST("api/lectures/{id}/archive")
    Call<LectureModels.LectureResponse> archiveLecture(@Path("id") String lectureId);

    @GET("api/lectures/{id}/participants")
    Call<LectureModels.ParticipantsResponse> listParticipants(@Path("id") String lectureId);

    @GET("api/lectures/{id}/timeline")
    Call<IntelligenceModels.TimelineResponse> getTimeline(@Path("id") String lectureId,
                                                          @Query("bucketSec") Integer bucketSec);

    @GET("api/lectures/{id}/analytics")
    Call<IntelligenceModels.AnalyticsResponse> getAnalytics(@Path("id") String lectureId,
                                                            @Query("bucketSec") Integer bucketSec);

    // Materials
    @Multipart
    @POST("api/lectures/{id}/materials")
    Call<MaterialModels.MaterialResponse> uploadMaterial(@Path("id") String lectureId,
                                                         @Part MultipartBody.Part file);

    @GET("api/lectures/{id}/materials")
    Call<MaterialModels.MaterialsResponse> listMaterials(@Path("id") String lectureId);

    @Streaming
    @GET("api/lectures/{id}/materials/{materialId}/file")
    Call<ResponseBody> downloadMaterialFile(@Path("id") String lectureId,
                                            @Path("materialId") String materialId);

    @DELETE("api/lectures/{id}/materials/{materialId}")
    Call<LectureModels.DeleteResponse> deleteMaterial(@Path("id") String lectureId,
                                                      @Path("materialId") String materialId);

    // Canonical Synthesized Notes
    @POST("api/lectures/{id}/notes/synthesize")
    Call<AiNoteModels.NoteResponse> synthesizeNote(@Path("id") String lectureId,
                                                   @Body AiNoteModels.SynthesizeNoteRequest request);

    @GET("api/lectures/{id}/notes")
    Call<AiNoteModels.NotesResponse> listNotes(@Path("id") String lectureId);

    // Observations (note backend route /api/observations/lectures/:id)
    @POST("api/observations")
    Call<ObservationModels.ObservationSubmitResponse> createObservationJson(
            @Body ObservationModels.CreateObservationRequest request);

    @Multipart
    @POST("api/observations")
    Call<ObservationModels.ObservationSubmitResponse> createObservationMultipart(
            @Part("lectureId") RequestBody lectureId,
            @Part("type") RequestBody type,
            @Part("text") RequestBody text,
            @Part("elapsedSec") RequestBody elapsedSec,
            @Part("idempotencyKey") RequestBody idempotencyKey,
            @Part MultipartBody.Part image);

    @GET("api/observations/lectures/{id}")
    Call<ObservationModels.ObservationsResponse> listObservations(@Path("id") String lectureId,
                                                                @Query("type") String type,
                                                                @Query("student") String studentId,
                                                                @Query("after") Integer afterSec);

    // Clusters & Insights (note backend route /api/clusters/:id/*)
    @GET("api/clusters/{id}/clusters")
    Call<IntelligenceModels.ClustersResponse> listClusters(@Path("id") String lectureId);

    @GET("api/clusters/{id}/insights")
    Call<IntelligenceModels.InsightsResponse> listInsights(@Path("id") String lectureId);

    // AI Q&A
    @POST("api/ai/query")
    Call<AiNoteModels.AiQueryResponse> queryAi(@Body AiNoteModels.AiQueryRequest request);

    // Learning Gaps & Evidence Profile
    @GET("api/students/{id}/learning-gaps")
    Call<LearningGapModels.LearningGapsResponse> getLearningGaps(@Path("id") String studentIdOrMe,
                                                                 @Query("lectureId") String lectureId);
}
