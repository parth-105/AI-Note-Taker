package com.lecturepulse.app.data.model;

import com.google.gson.annotations.SerializedName;

import java.util.List;
import java.util.Map;

public final class IntelligenceModels {

    private IntelligenceModels() {
    }

    public static final class ObservationClusterDto {
        @SerializedName("_id") public String id;
        @SerializedName("lectureId") public String lectureId;
        @SerializedName("category") public String category;
        @SerializedName("label") public String label;
        @SerializedName("memberIds") public List<String> memberIds;
        @SerializedName("studentIds") public List<String> studentIds;
        @SerializedName("participantCount") public int participantCount;
        @SerializedName("createdAt") public String createdAt;
        @SerializedName("updatedAt") public String updatedAt;
    }

    public static final class ClustersResponse {
        @SerializedName("clusters") public List<ObservationClusterDto> clusters;
    }

    public static final class ElapsedRangeDto {
        @SerializedName("start") public int start;
        @SerializedName("end") public int end;
    }

    public static final class InsightEvidenceDto {
        @SerializedName("observationIds") public List<String> observationIds;
        @SerializedName("participantCount") public int participantCount;
        @SerializedName("elapsedSecRange") public ElapsedRangeDto elapsedSecRange;
    }

    public static final class LectureInsightDto {
        @SerializedName("_id") public String id;
        @SerializedName("lectureId") public String lectureId;
        @SerializedName("type") public String type;
        @SerializedName("title") public String title;
        @SerializedName("description") public String description;
        @SerializedName("evidence") public InsightEvidenceDto evidence;
        @SerializedName("createdAt") public String createdAt;
    }

    public static final class InsightsResponse {
        @SerializedName("insights") public List<LectureInsightDto> insights;
    }

    public static final class TimelineBucketDto {
        @SerializedName("bucket") public int bucket;
        @SerializedName("minute") public int minute;
        @SerializedName("startSec") public int startSec;
        @SerializedName("endSec") public int endSec;
        @SerializedName("count") public int count;
        @SerializedName("types") public Map<String, Integer> types;
        @SerializedName("uniqueStudents") public int uniqueStudents;

        public int typeCount(String type) {
            if (types == null) {
                return 0;
            }
            Integer val = types.get(type);
            return val != null ? val : 0;
        }
    }

    public static final class TimelineResponse {
        @SerializedName("lectureId") public String lectureId;
        @SerializedName("bucketSec") public int bucketSec;
        @SerializedName("timeline") public List<TimelineBucketDto> timeline;
    }

    public static final class FacultyCountsDto {
        @SerializedName("lectureId") public String lectureId;
        @SerializedName("onlineStudents") public int onlineStudents;
        @SerializedName("totalParticipants") public int totalParticipants;
        @SerializedName("totalObservations") public int totalObservations;
        @SerializedName("byType") public Map<String, Integer> byType;

        public int getTypeCount(String key) {
            if (byType == null) {
                return 0;
            }
            Integer v = byType.get(key);
            return v != null ? v : 0;
        }
    }

    public static final class AnalyticsResponse {
        @SerializedName("lectureId") public String lectureId;
        @SerializedName("status") public String status;
        @SerializedName("statistics") public LectureModels.LectureStatisticsDto statistics;
        @SerializedName("counts") public FacultyCountsDto counts;
        @SerializedName("activeParticipants") public int activeParticipants;
        @SerializedName("timeline") public List<TimelineBucketDto> timeline;
        @SerializedName("topClusters") public List<ObservationClusterDto> topClusters;
        @SerializedName("insights") public List<LectureInsightDto> insights;
    }
}
