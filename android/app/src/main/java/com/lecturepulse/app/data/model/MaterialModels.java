package com.lecturepulse.app.data.model;

import com.google.gson.annotations.SerializedName;

import java.util.List;

public final class MaterialModels {

    private MaterialModels() {
    }

    public static final class MaterialPageDto {
        @SerializedName("index") public int index;
        @SerializedName("text") public String text;
    }

    public static final class MaterialExtractionDto {
        @SerializedName("status") public String status;
        @SerializedName("pages") public List<MaterialPageDto> pages;
        @SerializedName("fullText") public String fullText;
        @SerializedName("wordCount") public int wordCount;
    }

    public static final class LectureMaterialDto {
        @SerializedName("_id") public String id;
        @SerializedName("lectureId") public String lectureId;
        @SerializedName("uploaderId") public String uploaderId;
        @SerializedName("filename") public String filename;
        @SerializedName("originalName") public String originalName;
        @SerializedName("mime") public String mime;
        @SerializedName("sizeBytes") public long sizeBytes;
        @SerializedName("storageUrl") public String storageUrl;
        @SerializedName("format") public String format;
        @SerializedName("extraction") public MaterialExtractionDto extraction;
        @SerializedName("createdAt") public String createdAt;

        public String getDisplayName() {
            if (originalName != null && !originalName.trim().isEmpty()) {
                return originalName;
            }
            return filename != null ? filename : "material";
        }

        public String getExtractionStatus() {
            return extraction != null && extraction.status != null ? extraction.status : "pending";
        }
    }

    public static final class MaterialResponse {
        @SerializedName("material") public LectureMaterialDto material;
    }

    public static final class MaterialsResponse {
        @SerializedName("materials") public List<LectureMaterialDto> materials;
    }
}
