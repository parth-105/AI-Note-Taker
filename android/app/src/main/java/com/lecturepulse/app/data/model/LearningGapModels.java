package com.lecturepulse.app.data.model;

import com.google.gson.annotations.SerializedName;

import java.util.List;

public final class LearningGapModels {

    private LearningGapModels() {
    }

    public static final class LearningGapDto {
        @SerializedName("clusterId") public String clusterId;
        @SerializedName("label") public String label;
        @SerializedName("participantCount") public int participantCount;
        @SerializedName("priority") public String priority;
        @SerializedName("reason") public String reason;
    }

    public static final class EvidenceProfileDto {
        @SerializedName("studentId") public String studentId;
        @SerializedName("lectureId") public String lectureId;
        @SerializedName("topicsCovered") public List<String> topicsCovered;
        @SerializedName("topicsMarkedImportant") public List<String> topicsMarkedImportant;
        @SerializedName("topicsQuestioned") public List<String> topicsQuestioned;
        @SerializedName("topicsReportedConfusing") public List<String> topicsReportedConfusing;
        @SerializedName("participationCount") public int participationCount;
        @SerializedName("duplicateCount") public int duplicateCount;
        @SerializedName("understandingClaim") public String understandingClaim;
        @SerializedName("policy") public String policy;
    }

    public static final class LearningGapsResponse {
        @SerializedName("gaps") public List<LearningGapDto> gaps;
        @SerializedName("evidenceProfile") public EvidenceProfileDto evidenceProfile;
    }
}
