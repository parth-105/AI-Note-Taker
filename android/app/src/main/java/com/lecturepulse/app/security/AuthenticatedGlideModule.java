package com.lecturepulse.app.security;

import android.content.Context;

import androidx.annotation.NonNull;

import com.bumptech.glide.Glide;
import com.bumptech.glide.Registry;
import com.bumptech.glide.annotation.GlideModule;
import com.bumptech.glide.integration.okhttp3.OkHttpUrlLoader;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.module.AppGlideModule;
import com.lecturepulse.app.LecturePulseApp;

import java.io.InputStream;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;

/**
 * Registers Glide with an origin-scoped authenticated OkHttpClient so local backend
 * /uploads/images/:filename images load with Bearer auth while third-party Cloudinary
 * URLs NEVER receive the backend JWT.
 */
@GlideModule
public final class AuthenticatedGlideModule extends AppGlideModule {

    @Override
    public boolean isManifestParsingEnabled() {
        return false;
    }

    @Override
    public void registerComponents(@NonNull Context context,
                                   @NonNull Glide glide,
                                   @NonNull Registry registry) {
        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .addInterceptor(chain -> {
                    Request req = chain.request();
                    LecturePulseApp app = LecturePulseApp.getInstance(context);
                    if (app != null) {
                        String origin = app.getPreferences().getServerOrigin();
                        String token = app.getSessionStore().getToken();
                        if (token != null && !token.isEmpty()
                                && AuthInterceptor.matchesOrigin(req.url(), origin)) {
                            req = req.newBuilder()
                                    .header("Authorization", "Bearer " + token)
                                    .build();
                        }
                    }
                    return chain.proceed(req);
                })
                .build();

        registry.replace(GlideUrl.class, InputStream.class, new OkHttpUrlLoader.Factory(client));
    }
}
