package com.lecturepulse.app.data.repository;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.data.api.ApiClient;
import com.lecturepulse.app.data.api.ApiErrorParser;
import com.lecturepulse.app.data.model.LectureModels;
import com.lecturepulse.app.data.model.MaterialModels;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public final class MaterialRepository {

    private final ApiClient apiClient;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();

    public MaterialRepository(@NonNull ApiClient apiClient) {
        this.apiClient = apiClient;
    }

    public LiveData<Resource<List<MaterialModels.LectureMaterialDto>>> listMaterials(@NonNull String lectureId) {
        MutableLiveData<Resource<List<MaterialModels.LectureMaterialDto>>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        apiClient.getService().listMaterials(lectureId).enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<MaterialModels.MaterialsResponse> call,
                                   @NonNull Response<MaterialModels.MaterialsResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<MaterialModels.LectureMaterialDto> list = response.body().materials;
                    live.setValue(Resource.success(list != null ? list : Collections.emptyList()));
                } else {
                    live.setValue(Resource.error(ApiErrorParser.parse(response, "Could not load materials"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<MaterialModels.MaterialsResponse> call, @NonNull Throwable t) {
                live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Could not load materials")));
            }
        });
        return live;
    }

    public LiveData<Resource<MaterialModels.LectureMaterialDto>> uploadMaterial(
            @NonNull String lectureId,
            @NonNull File file,
            @NonNull String displayName,
            @NonNull String mimeType) {
        MutableLiveData<Resource<MaterialModels.LectureMaterialDto>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        RequestBody rb = RequestBody.create(file, MediaType.parse(mimeType));
        MultipartBody.Part part = MultipartBody.Part.createFormData("file", displayName, rb);
        apiClient.getService().uploadMaterial(lectureId, part).enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<MaterialModels.MaterialResponse> call,
                                   @NonNull Response<MaterialModels.MaterialResponse> response) {
                if (response.isSuccessful() && response.body() != null && response.body().material != null) {
                    live.setValue(Resource.success(response.body().material));
                } else {
                    live.setValue(Resource.error(ApiErrorParser.parse(response, "Material upload failed"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<MaterialModels.MaterialResponse> call, @NonNull Throwable t) {
                live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Material upload failed")));
            }
        });
        return live;
    }

    public LiveData<Resource<Boolean>> deleteMaterial(@NonNull String lectureId, @NonNull String materialId) {
        MutableLiveData<Resource<Boolean>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        apiClient.getService().deleteMaterial(lectureId, materialId).enqueue(new Callback<>() {
            @Override
            public void onResponse(@NonNull Call<LectureModels.DeleteResponse> call,
                                   @NonNull Response<LectureModels.DeleteResponse> response) {
                if (response.isSuccessful()) {
                    live.setValue(Resource.success(true));
                } else {
                    live.setValue(Resource.error(ApiErrorParser.parse(response, "Could not delete material"), response.code()));
                }
            }

            @Override
            public void onFailure(@NonNull Call<LectureModels.DeleteResponse> call, @NonNull Throwable t) {
                live.setValue(Resource.error(ApiErrorParser.parseThrowable(t, "Could not delete material")));
            }
        });
        return live;
    }

    public LiveData<Resource<File>> downloadMaterialToCache(@NonNull Context context,
                                                            @NonNull String lectureId,
                                                            @NonNull MaterialModels.LectureMaterialDto material) {
        MutableLiveData<Resource<File>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        Context app = context.getApplicationContext();

        ioExecutor.execute(() -> {
            try {
                Response<ResponseBody> response = apiClient.getService()
                        .downloadMaterialFile(lectureId, material.id).execute();
                if (!response.isSuccessful() || response.body() == null) {
                    live.postValue(Resource.error(ApiErrorParser.parse(response, "Download failed"), response.code()));
                    return;
                }
                File dir = new File(app.getCacheDir(), "materials");
                if (!dir.exists() && !dir.mkdirs()) {
                    live.postValue(Resource.error("Cannot create download folder"));
                    return;
                }
                String safeName = material.getDisplayName().replaceAll("[^a-zA-Z0-9._-]", "_");
                File outFile = new File(dir, safeName);
                try (InputStream in = response.body().byteStream();
                     FileOutputStream out = new FileOutputStream(outFile)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                    }
                    out.flush();
                }
                live.postValue(Resource.success(outFile));
            } catch (Exception e) {
                live.postValue(Resource.error(ApiErrorParser.parseThrowable(e, "Download failed")));
            }
        });
        return live;
    }
}
