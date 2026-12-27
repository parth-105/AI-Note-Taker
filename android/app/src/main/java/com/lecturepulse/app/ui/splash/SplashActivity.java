package com.lecturepulse.app.ui.splash;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.splashscreen.SplashScreen;

import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.databinding.ActivitySplashBinding;
import com.lecturepulse.app.ui.auth.AuthActivity;
import com.lecturepulse.app.ui.common.WindowInsetsHelper;
import com.lecturepulse.app.ui.faculty.FacultyMainActivity;
import com.lecturepulse.app.ui.student.StudentMainActivity;

public class SplashActivity extends AppCompatActivity {

    private ActivitySplashBinding binding;
    private boolean navigated;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
        binding = ActivitySplashBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        WindowInsetsHelper.applySystemBars(binding.getRoot(), true, true);

        // Crisp subtle entrance motion
        binding.ivBrandMark.setScaleX(0.82f);
        binding.ivBrandMark.setScaleY(0.82f);
        binding.ivBrandMark.setAlpha(0f);
        binding.ivBrandMark.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(380).start();

        LecturePulseApp app = LecturePulseApp.from(this);
        if (!app.getSessionStore().hasToken()) {
            new Handler(Looper.getMainLooper()).postDelayed(this::goAuth, 500L);
            return;
        }

        app.getAuthRepository().fetchMe().observe(this, res -> {
            if (res.status == Resource.Status.LOADING || navigated) {
                return;
            }
            if (res.status == Resource.Status.SUCCESS && res.data != null) {
                routeByRole(res.data.role);
            } else if (res.httpCode == 401 || res.httpCode == 404) {
                app.getAuthRepository().logout();
                goAuth();
            } else {
                // Server temporarily offline: trust cached Tink profile if present
                String cachedRole = app.getSessionStore().getUserRole();
                if (cachedRole != null && !cachedRole.isEmpty()) {
                    routeByRole(cachedRole);
                } else {
                    goAuth();
                }
            }
        });
    }

    private void routeByRole(@Nullable String role) {
        navigated = true;
        Intent intent = "FACULTY".equalsIgnoreCase(role)
                ? new Intent(this, FacultyMainActivity.class)
                : new Intent(this, StudentMainActivity.class);
        startActivity(intent);
        finish();
    }

    private void goAuth() {
        if (navigated) return;
        navigated = true;
        startActivity(new Intent(this, AuthActivity.class));
        finish();
    }
}
