package com.lecturepulse.app.data.model;

import com.google.gson.annotations.SerializedName;

import java.util.List;

public final class ObservationModels {

    private ObservationModels() {
    }

    public static final class ObservationImageDto {
        @SerializedName("type") public String type;
        @SerializedName("mime") public String mime;
        @SerializedName("storage") public String storage;
        @SerializedName("url") public String url;
        @SerializedName("width") public Integer width;
        @SerializedName("height") public Integer height;
        @SerializedName("sizeBytes") public Long sizeBytes;
        @SerializedName("ocrStatus") public String ocrStatus;
        @SerializedName("ocrConfidence") public Double ocrConfidence;

        public boolean hasImageUrl() {
            return url != null && !url.trim().isEmpty();
        }
    }

    public static final class ClassificationDto {
        @SerializedName("type") public String type;
        @SerializedName("confidence") public double confidence;
        @SerializedName("matchedTerms") public List<String> matchedTerms;
        @SerializedName("classifiedAt") public String classifiedAt;
    }

    public static final class ObservationDto {
        @SerializedName("_id") public String mongoId;
        @SerializedName("id") public String virtualId;
        @SerializedName("lectureId") public String lectureId;
        @SerializedName("studentId") public String studentId;
        @SerializedName("type") public String type;
        @SerializedName("effectiveType") public String effectiveType;
        @SerializedName("text") public String text;
        @SerializedName("image") public ObservationImageDto image;
        @SerializedName("ocrText") public String ocrText;
        @SerializedName("classification") public ClassificationDto classification;
        @SerializedName("elapsedSec") public int elapsedSec;
        @SerializedName("isDuplicate") public boolean isDuplicate;
        @SerializedName("duplicateOf") public String duplicateOf;
        @SerializedName("clusterRef") public String clusterRef;
        @SerializedName("source") public String source;
        @SerializedName("idempotencyKey") public String idempotencyKey;
        @SerializedName("createdAt") public String createdAt;

        public String getResolvedId() {
            if (mongoId != null && !mongoId.isEmpty()) {
                return mongoId;
            }
            return virtualId != null ? virtualId : "";
        }

        public String getResolvedType() {
            if (effectiveType != null && !effectiveType.trim().isEmpty()) {
                return effectiveType;
            }
            return type != null && !type.trim().isEmpty() ? type : "NOTE";
        }

        public boolean hasImage() {
            return image != null && image.hasImageUrl();
        }

        public boolean hasOcrText() {
            return ocrText != null && !ocrText.trim().isEmpty();
        }
    }

    public static final class CreateObservationRequest {
        @SerializedName("lectureId") public final String lectureId;
        @SerializedName("type") public final String type;
        @SerializedName("text") public final String text;
        @SerializedName("elapsedSec") public final int elapsedSec;
        @SerializedName("idempotencyKey") public final String idempotencyKey;

        public CreateObservationRequest(String lectureId, String type, String text,
                                        int elapsedSec, String idempotencyKey) {
            this.lectureId = lectureId;
            this.type = type;
            this.text = text;
            this.elapsedSec = elapsedSec;
            this.idempotencyKey = idempotencyKey;
        }
    }

    /**
     * Handles both HTTP 201 { observation, clusters, insights } and HTTP 200 idempotent hit
     * { observation, duplicate: true }.
     */
    public static final class ObservationSubmitResponse {
        @SerializedName("observation") public ObservationDto observation;
        @SerializedName("duplicate") public Boolean duplicate;
        @SerializedName("clusters") public List<IntelligenceModels.ObservationClusterDto> clusters;
        @SerializedName("insights") public List<IntelligenceModels.LectureInsightDto> insights;

        public boolean isIdempotentHit() {
            return Boolean.TRUE.equals(duplicate);
        }
    }

    public static final class ObservationsResponse {
        @SerializedName("observations") public List<ObservationDto> observations;
    }
}
