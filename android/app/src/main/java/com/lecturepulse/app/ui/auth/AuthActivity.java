package com.lecturepulse.app.ui.auth;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;

import com.lecturepulse.app.R;
import com.lecturepulse.app.databinding.ActivityAuthBinding;
import com.lecturepulse.app.ui.common.WindowInsetsHelper;
import com.lecturepulse.app.ui.faculty.FacultyMainActivity;
import com.lecturepulse.app.ui.student.StudentMainActivity;

public class AuthActivity extends AppCompatActivity {

    public static final String EXTRA_SESSION_EXPIRED = "extra_session_expired";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ActivityAuthBinding binding = ActivityAuthBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        WindowInsetsHelper.applySystemBars(binding.getRoot(), true, true);

        if (getIntent().getBooleanExtra(EXTRA_SESSION_EXPIRED, false)) {
            binding.bannerSessionExpired.setVisibility(View.VISIBLE);
        }

        if (savedInstanceState == null) {
            showFragment(new LoginFragment(), false);
        }
    }

    public void showFragment(@NonNull Fragment fragment, boolean addToBackStack) {
        var tx = getSupportFragmentManager()
                .beginTransaction()
                .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out)
                .replace(R.id.authContainer, fragment);
        if (addToBackStack) {
            tx.addToBackStack(null);
        }
        tx.commit();
    }

    public void navigateToHome(@NonNull String role) {
        Intent intent = "FACULTY".equalsIgnoreCase(role)
                ? new Intent(this, FacultyMainActivity.class)
                : new Intent(this, StudentMainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
