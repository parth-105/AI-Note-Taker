package com.lecturepulse.app.data.model;

import com.google.gson.annotations.SerializedName;

public final class AuthModels {

    private AuthModels() {
    }

    public static final class LoginRequest {
        @SerializedName("email") public final String email;
        @SerializedName("password") public final String password;

        public LoginRequest(String email, String password) {
            this.email = email;
            this.password = password;
        }
    }

    public static final class RegisterRequest {
        @SerializedName("name") public final String name;
        @SerializedName("email") public final String email;
        @SerializedName("password") public final String password;
        @SerializedName("role") public final String role;

        public RegisterRequest(String name, String email, String password, String role) {
            this.name = name;
            this.email = email;
            this.password = password;
            this.role = role;
        }
    }

    public static final class UserDto {
        @SerializedName("id") public String id;
        @SerializedName("name") public String name;
        @SerializedName("email") public String email;
        @SerializedName("role") public String role;
    }

    public static final class AuthResponse {
        @SerializedName("token") public String token;
        @SerializedName("user") public UserDto user;
    }
}
