package com.lecturepulse.app.ui.common;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;
import com.lecturepulse.app.databinding.ActivityImageZoomBinding;

/**
 * Full-screen pinch/double-tap zoomable image viewer powered by PhotoView and AuthenticatedGlideModule.
 */
public class ImageZoomActivity extends AppCompatActivity {

    public static final String EXTRA_IMAGE_URL = "extra_image_url";
    public static final String EXTRA_CAPTION = "extra_caption";

    public static Intent createIntent(@NonNull Context context, @NonNull String url, @Nullable String caption) {
        Intent i = new Intent(context, ImageZoomActivity.class);
        i.putExtra(EXTRA_IMAGE_URL, url);
        i.putExtra(EXTRA_CAPTION, caption);
        return i;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ActivityImageZoomBinding binding = ActivityImageZoomBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        WindowInsetsHelper.applySystemBars(binding.topScrim, true, false);
        WindowInsetsHelper.applySystemBars(binding.tvCaption, false, true);

        String url = getIntent().getStringExtra(EXTRA_IMAGE_URL);
        String caption = getIntent().getStringExtra(EXTRA_CAPTION);

        binding.btnClose.setOnClickListener(v -> finish());
        binding.tvCaption.setText(caption != null && !caption.trim().isEmpty() ? caption.trim() : "Observation image");

        binding.ivFullImage.setMaximumScale(5.0f);
        binding.ivFullImage.setMediumScale(2.2f);
        if (url != null && !url.isEmpty()) {
            Glide.with(this)
                    .load(url)
                    .into(binding.ivFullImage);
        }
    }
}
