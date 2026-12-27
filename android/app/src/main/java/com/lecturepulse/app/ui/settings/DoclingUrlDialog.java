package com.lecturepulse.app.ui.settings;

import android.content.Context;
import android.view.LayoutInflater;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.Validators;
import com.lecturepulse.app.databinding.DialogDoclingUrlBinding;

/**
 * Faculty dialog to update the dynamic IBM Docling Cloudflare tunnel URL on the backend
 * without embedding DOCLING_API_KEY in the APK or redeploying the server.
 */
public final class DoclingUrlDialog {

    public interface OnUrlSubmitted {
        void onSubmit(@NonNull String url);
    }

    private DoclingUrlDialog() {
    }

    public static void show(@NonNull Context context,
                            @Nullable String currentUrl,
                            @NonNull OnUrlSubmitted callback) {
        DialogDoclingUrlBinding binding = DialogDoclingUrlBinding.inflate(LayoutInflater.from(context));
        if (currentUrl != null && !currentUrl.trim().isEmpty()) {
            binding.etDoclingUrl.setText(currentUrl.trim());
            binding.etDoclingUrl.setSelection(binding.etDoclingUrl.getText().length());
        }

        AlertDialog dialog = new MaterialAlertDialogBuilder(context)
                .setView(binding.getRoot())
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.docling_save_check, null)
                .create();

        dialog.setOnShowListener(d -> {
            Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            positive.setOnClickListener(v -> {
                String raw = binding.etDoclingUrl.getText() != null
                        ? binding.etDoclingUrl.getText().toString().trim()
                        : "";
                if (!Validators.isValidDoclingUrl(raw)) {
                    binding.tilDoclingUrl.setError(context.getString(R.string.docling_invalid_url));
                    return;
                }
                binding.tilDoclingUrl.setError(null);
                dialog.dismiss();
                callback.onSubmit(raw);
            });
        });

        dialog.show();
    }
}
