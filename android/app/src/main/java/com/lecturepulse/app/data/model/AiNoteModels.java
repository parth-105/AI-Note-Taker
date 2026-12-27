package com.lecturepulse.app.data.model;

import com.google.gson.annotations.SerializedName;

import java.util.List;

public final class AiNoteModels {

    private AiNoteModels() {
    }

    public static final class AiQueryRequest {
        @SerializedName("lectureId") public final String lectureId;
        @SerializedName("question") public final String question;

        public AiQueryRequest(String lectureId, String question) {
            this.lectureId = lectureId;
            this.question = question;
        }
    }

    public static final class AiEvidenceObservationDto {
        @SerializedName("_id") public String id;
        @SerializedName("type") public String type;
        @SerializedName("effectiveType") public String effectiveType;
        @SerializedName("text") public String text;
        @SerializedName("ocrText") public String ocrText;
        @SerializedName("clusterRef") public String clusterRef;
        @SerializedName("elapsedSec") public int elapsedSec;
        @SerializedName("score") public double score;

        public String getResolvedType() {
            return effectiveType != null && !effectiveType.isEmpty() ? effectiveType : type;
        }
    }

    public static final class AiEvidenceMaterialDto {
        @SerializedName("materialId") public String materialId;
        @SerializedName("materialName") public String materialName;
        @SerializedName("format") public String format;
        @SerializedName("pageIndex") public int pageIndex;
        @SerializedName("text") public String text;
        @SerializedName("score") public double score;
    }

    public static final class AiEvidenceDto {
        @SerializedName("lectureId") public String lectureId;
        @SerializedName("question") public String question;
        @SerializedName("observations") public List<AiEvidenceObservationDto> observations;
        @SerializedName("materials") public List<AiEvidenceMaterialDto> materials;
        @SerializedName("observationCount") public int observationCount;
        @SerializedName("materialChunkCount") public int materialChunkCount;
        @SerializedName("clusters") public List<IntelligenceModels.ObservationClusterDto> clusters;
        @SerializedName("insights") public List<IntelligenceModels.LectureInsightDto> insights;
    }

    public static final class AiQueryResponse {
        @SerializedName("answer") public String answer;
        @SerializedName("provider") public String provider;
        @SerializedName("model") public String model;
        @SerializedName("generationError") public String generationError;
        @SerializedName("evidence") public AiEvidenceDto evidence;
    }

    public static final class SynthesizeNoteRequest {
        @SerializedName("question") public final String question;
        @SerializedName("maxTokens") public final Integer maxTokens;

        public SynthesizeNoteRequest(String question, Integer maxTokens) {
            this.question = question;
            this.maxTokens = maxTokens;
        }
    }

    public static final class NoteSectionsDto {
        @SerializedName("importantPoints") public List<String> importantPoints;
        @SerializedName("commonQuestions") public List<String> commonQuestions;
        @SerializedName("confusionPoints") public List<String> confusionPoints;
        @SerializedName("coveredTopics") public List<String> coveredTopics;
        @SerializedName("optionalNotes") public List<String> optionalNotes;
    }

    public static final class NoteEvidenceClusterDto {
        @SerializedName("clusterId") public String clusterId;
        @SerializedName("label") public String label;
        @SerializedName("participantCount") public int participantCount;
    }

    public static final class NoteGenerationDto {
        @SerializedName("provider") public String provider;
        @SerializedName("model") public String model;
        @SerializedName("generationError") public String generationError;
        @SerializedName("evidenceObservationCount") public int evidenceObservationCount;
        @SerializedName("materialPagesCovered") public int materialPagesCovered;
        @SerializedName("materialPagesTotal") public int materialPagesTotal;
        @SerializedName("batchCount") public int batchCount;
    }

    public static final class SynthesizedNoteDto {
        @SerializedName("_id") public String id;
        @SerializedName("lectureId") public String lectureId;
        @SerializedName("title") public String title;
        @SerializedName("summary") public String summary;
        @SerializedName("sections") public NoteSectionsDto sections;
        @SerializedName("evidenceClusters") public List<NoteEvidenceClusterDto> evidenceClusters;
        @SerializedName("generation") public NoteGenerationDto generation;
        @SerializedName("createdAt") public String createdAt;
    }

    public static final class NoteResponse {
        @SerializedName("note") public SynthesizedNoteDto note;
        @SerializedName("materialCount") public int materialCount;
    }

    public static final class NotesResponse {
        @SerializedName("notes") public List<SynthesizedNoteDto> notes;
    }
}
