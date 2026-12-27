package com.lecturepulse.app.ui.common;

import android.content.res.ColorStateList;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.R;

/**
 * Deterministic theme-aware circular initials avatar helper (zero external dependencies).
 */
public final class AvatarHelper {

    private static final int[][] PALETTE_ATTRS = new int[][]{
            {com.google.android.material.R.attr.colorPrimaryContainer, com.google.android.material.R.attr.colorOnPrimaryContainer},
            {R.attr.cliColorQuestionContainer, R.attr.cliColorQuestion},
            {R.attr.cliColorExampleContainer, R.attr.cliColorExample},
            {R.attr.cliColorImportantContainer, R.attr.cliColorImportant},
            {R.attr.cliColorConfusionContainer, R.attr.cliColorConfusion},
            {com.google.android.material.R.attr.colorSecondaryContainer, com.google.android.material.R.attr.colorOnSecondaryContainer},
    };

    private AvatarHelper() {
    }

    public static void bind(@NonNull TextView view, @Nullable String name) {
        String safe = name == null ? "" : name.trim();
        view.setText(extractInitials(safe));
        int idx = Math.abs(safe.toLowerCase().hashCode()) % PALETTE_ATTRS.length;
        int bg = MaterialColors.getColor(view, PALETTE_ATTRS[idx][0]);
        int fg = MaterialColors.getColor(view, PALETTE_ATTRS[idx][1]);
        view.setBackgroundResource(R.drawable.bg_circle);
        view.setBackgroundTintList(ColorStateList.valueOf(bg));
        view.setTextColor(fg);
    }

    @NonNull
    public static String extractInitials(@Nullable String name) {
        if (name == null || name.trim().isEmpty()) {
            return "LP";
        }
        String[] parts = name.trim().split("\\s+");
        if (parts.length == 1) {
            return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase();
        }
        String first = parts[0].isEmpty() ? "" : parts[0].substring(0, 1);
        String last = parts[parts.length - 1].isEmpty() ? "" : parts[parts.length - 1].substring(0, 1);
        return (first + last).toUpperCase();
    }
}
