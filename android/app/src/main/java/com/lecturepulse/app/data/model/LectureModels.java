package com.lecturepulse.app.data.model;

import com.google.gson.annotations.SerializedName;

import java.util.List;
import java.util.Map;

public final class LectureModels {

    private LectureModels() {
    }

    public static final class LectureOptionsDto {
        @SerializedName("allowImages") public Boolean allowImages;
        @SerializedName("allowText") public Boolean allowText;

        public LectureOptionsDto() {
        }

        public LectureOptionsDto(Boolean allowImages, Boolean allowText) {
            this.allowImages = allowImages;
            this.allowText = allowText;
        }

        public boolean isImagesAllowed() {
            return allowImages == null || allowImages;
        }

        public boolean isTextAllowed() {
            return allowText == null || allowText;
        }
    }

    public static final class LectureStatisticsDto {
        @SerializedName("totalObservations") public int totalObservations;
        @SerializedName("participationCount") public int participationCount;
        @SerializedName("observationTypeCounts") public Map<String, Integer> observationTypeCounts;
    }

    public static final class LectureDto {
        @SerializedName("_id") public String id;
        @SerializedName("title") public String title;
        @SerializedName("subject") public String subject;
        @SerializedName("topic") public String topic;
        @SerializedName("description") public String description;
        @SerializedName("facultyId") public String facultyId;
        @SerializedName("sessionCode") public String sessionCode;
        @SerializedName("startTime") public String startTime;
        @SerializedName("endTime") public String endTime;
        @SerializedName("status") public String status;
        @SerializedName("studentCount") public int studentCount;
        @SerializedName("options") public LectureOptionsDto options;
        @SerializedName("statistics") public LectureStatisticsDto statistics;
        @SerializedName("createdAt") public String createdAt;
        @SerializedName("updatedAt") public String updatedAt;

        public boolean isActive() {
            return "ACTIVE".equalsIgnoreCase(status);
        }

        public boolean isDraft() {
            return "DRAFT".equalsIgnoreCase(status);
        }

        public boolean isEnded() {
            return "ENDED".equalsIgnoreCase(status);
        }

        public boolean isArchived() {
            return "ARCHIVED".equalsIgnoreCase(status);
        }

        public boolean allowsImages() {
            return options == null || options.isImagesAllowed();
        }

        public boolean allowsText() {
            return options == null || options.isTextAllowed();
        }
    }

    public static final class CreateLectureRequest {
        @SerializedName("title") public final String title;
        @SerializedName("subject") public final String subject;
        @SerializedName("topic") public final String topic;
        @SerializedName("description") public final String description;
        @SerializedName("options") public final LectureOptionsDto options;

        public CreateLectureRequest(String title, String subject, String topic,
                                    String description, boolean allowImages, boolean allowText) {
            this.title = title;
            this.subject = subject;
            this.topic = topic;
            this.description = description;
            this.options = new LectureOptionsDto(allowImages, allowText);
        }
    }

    public static final class UpdateLectureRequest {
        @SerializedName("title") public String title;
        @SerializedName("subject") public String subject;
        @SerializedName("topic") public String topic;
        @SerializedName("description") public String description;
        @SerializedName("options") public LectureOptionsDto options;

        public UpdateLectureRequest(String title, String subject, String topic,
                                    String description, boolean allowImages, boolean allowText) {
            this.title = title;
            this.subject = subject;
            this.topic = topic;
            this.description = description;
            this.options = new LectureOptionsDto(allowImages, allowText);
        }
    }

    public static final class JoinLectureRequest {
        @SerializedName("code") public final String code;

        public JoinLectureRequest(String code) {
            this.code = code;
        }
    }

    public static final class LectureResponse {
        @SerializedName("lecture") public LectureDto lecture;
    }

    public static final class LecturesResponse {
        @SerializedName("lectures") public List<LectureDto> lectures;
    }

    public static final class JoinLectureResponse {
        @SerializedName("lecture") public LectureDto lecture;
        @SerializedName("rejoined") public boolean rejoined;
    }

    public static final class DeleteResponse {
        @SerializedName("deleted") public boolean deleted;
        @SerializedName("lectureId") public String lectureId;
        @SerializedName("materialId") public String materialId;
    }

    public static final class ParticipantUserDto {
        @SerializedName("_id") public String id;
        @SerializedName("name") public String name;
        @SerializedName("email") public String email;
        @SerializedName("role") public String role;
    }

    public static final class ParticipantDto {
        @SerializedName("_id") public String id;
        @SerializedName("lectureId") public String lectureId;
        @SerializedName("studentId") public ParticipantUserDto student;
        @SerializedName("joinedAt") public String joinedAt;
        @SerializedName("lastActiveAt") public String lastActiveAt;
    }

    public static final class ParticipantsResponse {
        @SerializedName("participants") public List<ParticipantDto> participants;
    }
}
