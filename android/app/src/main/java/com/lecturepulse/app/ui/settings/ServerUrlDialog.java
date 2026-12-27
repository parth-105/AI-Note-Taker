package com.lecturepulse.app.ui.settings;

import android.content.Context;
import android.view.LayoutInflater;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.lecturepulse.app.BuildConfig;
import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.core.AppPreferences;
import com.lecturepulse.app.core.Validators;
import com.lecturepulse.app.databinding.DialogServerUrlBinding;

public final class ServerUrlDialog {

    public interface OnUrlUpdated {
        void onUpdated(@NonNull String origin);
    }

    private ServerUrlDialog() {
    }

    public static void show(@NonNull Context context, @Nullable OnUrlUpdated callback) {
        LecturePulseApp app = LecturePulseApp.from(context);
        DialogServerUrlBinding binding = DialogServerUrlBinding.inflate(LayoutInflater.from(context));
        binding.etUrl.setText(app.getPreferences().getServerOrigin());

        new MaterialAlertDialogBuilder(context)
                .setView(binding.getRoot())
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Reset Default", (d, w) -> {
                    app.applyServerUrlChange(BuildConfig.API_BASE_URL);
                    if (callback != null) callback.onUpdated(app.getPreferences().getServerOrigin());
                })
                .setPositiveButton("Save", (d, w) -> {
                    String raw = binding.etUrl.getText() != null ? binding.etUrl.getText().toString().trim() : "";
                    String normalized = AppPreferences.normalizeBaseUrl(raw);
                    if (Validators.isValidServerUrl(normalized)) {
                        app.applyServerUrlChange(normalized);
                        if (callback != null) callback.onUpdated(app.getPreferences().getServerOrigin());
                    }
                })
                .show();
    }
}
