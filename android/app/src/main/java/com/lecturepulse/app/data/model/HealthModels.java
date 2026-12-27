package com.lecturepulse.app.data.model;

import com.google.gson.annotations.SerializedName;

import java.util.List;
import java.util.Map;

public final class HealthModels {

    private HealthModels() {
    }

    public static final class HealthReadyResponse {
        @SerializedName("ok") public boolean ok;
        @SerializedName("dbState") public int dbState;
    }

    public static final class ApiErrorDetails {
        @SerializedName("formErrors") public List<String> formErrors;
        @SerializedName("fieldErrors") public Map<String, List<String>> fieldErrors;
    }

    public static final class ApiErrorResponse {
        @SerializedName("message") public String message;
        @SerializedName("details") public ApiErrorDetails details;
    }

    public static final class DoclingStatusResponse {
        @SerializedName("enabled") public boolean enabled;
        @SerializedName("configuredUrl") public String configuredUrl;
        @SerializedName("source") public String source;
        @SerializedName("reachable") public boolean reachable;
    }

    public static final class DoclingUrlRequest {
        @SerializedName("url") public final String url;

        public DoclingUrlRequest(String url) {
            this.url = url;
        }
    }

    public static final class DoclingUrlResponse {
        @SerializedName("ok") public boolean ok;
        @SerializedName("doclingUrl") public String doclingUrl;
        @SerializedName("source") public String source;
    }
}
