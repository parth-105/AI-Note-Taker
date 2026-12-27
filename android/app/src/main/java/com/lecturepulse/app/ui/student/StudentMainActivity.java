package com.lecturepulse.app.ui.student;

import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;

import com.lecturepulse.app.R;
import com.lecturepulse.app.databinding.ActivityMainNavBinding;
import com.lecturepulse.app.ui.common.WindowInsetsHelper;
import com.lecturepulse.app.ui.settings.SettingsFragment;

public class StudentMainActivity extends AppCompatActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ActivityMainNavBinding binding = ActivityMainNavBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        WindowInsetsHelper.applySystemBars(binding.mainContainer, true, false);
        WindowInsetsHelper.applySystemBars(binding.bottomNav, false, true);

        binding.bottomNav.inflateMenu(R.menu.menu_student_main);
        binding.bottomNav.setOnItemSelectedListener(item -> {
            if (item.getItemId() == R.id.nav_settings) {
                show(new SettingsFragment());
            } else {
                show(new StudentHomeFragment());
            }
            return true;
        });

        if (savedInstanceState == null) {
            show(new StudentHomeFragment());
        }
    }

    private void show(@NonNull Fragment fragment) {
        getSupportFragmentManager()
                .beginTransaction()
                .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out)
                .replace(R.id.mainContainer, fragment)
                .commit();
    }
}
