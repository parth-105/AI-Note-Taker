package com.lecturepulse.app.ui.faculty;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.R;
import com.lecturepulse.app.databinding.ActivityProjectorCodeBinding;
import com.lecturepulse.app.ui.common.QrCodeHelper;
import com.lecturepulse.app.ui.common.WindowInsetsHelper;

public class ProjectorCodeActivity extends AppCompatActivity {

    private static final String EXTRA_TITLE = "title";
    private static final String EXTRA_CODE = "code";

    public static Intent createIntent(@NonNull Context context, @Nullable String title, @Nullable String code) {
        Intent i = new Intent(context, ProjectorCodeActivity.class);
        i.putExtra(EXTRA_TITLE, title);
        i.putExtra(EXTRA_CODE, code);
        return i;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ActivityProjectorCodeBinding binding = ActivityProjectorCodeBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        WindowInsetsHelper.applySystemBars(binding.getRoot(), true, true);

        String title = getIntent().getStringExtra(EXTRA_TITLE);
        String code = getIntent().getStringExtra(EXTRA_CODE);
        binding.tvTitle.setText(title != null ? title : "Live Lecture");
        binding.tvCode.setText(code != null ? code : "—");

        // Always keep QR high-contrast black-on-white for reliable classroom scanning
        if (code != null && !code.trim().isEmpty()) {
            int qrPx = Math.round(220 * getResources().getDisplayMetrics().density);
            Bitmap qr = QrCodeHelper.generate(
                    code.trim(),
                    qrPx,
                    0xFF111827,
                    0xFFFFFFFF
            );
            if (qr != null) {
                binding.ivQrCode.setImageBitmap(qr);
                binding.ivQrCode.setVisibility(View.VISIBLE);
            } else {
                binding.ivQrCode.setVisibility(View.GONE);
            }
        } else {
            binding.ivQrCode.setVisibility(View.GONE);
        }

        binding.btnClose.setOnClickListener(v -> finish());
        binding.btnCopy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && code != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Session Code", code));
                LecturePulseApp.from(this).getFeedbackManager().playSuccess(binding.btnCopy);
                Toast.makeText(this, R.string.copied_code, Toast.LENGTH_SHORT).show();
            }
        });
        binding.btnShare.setOnClickListener(v -> {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_TEXT, "Join \"" + (title != null ? title : "lecture")
                    + "\" on LecturePulse with code: " + (code != null ? code : ""));
            startActivity(Intent.createChooser(share, "Share session code"));
        });
    }
}
