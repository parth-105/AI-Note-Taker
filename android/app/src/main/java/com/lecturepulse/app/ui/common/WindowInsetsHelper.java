package com.lecturepulse.app.ui.common;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * Applies Android 15 edge-to-edge system bar insets idempotently (captures initial padding once
 * so repeated inset dispatches never double-pad views).
 */
public final class WindowInsetsHelper {

    private WindowInsetsHelper() {
    }

    public static void applySystemBars(@NonNull View view, boolean applyTop, boolean applyBottom) {
        final int baseLeft = view.getPaddingLeft();
        final int baseTop = view.getPaddingTop();
        final int baseRight = view.getPaddingRight();
        final int baseBottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(
                    baseLeft + bars.left,
                    baseTop + (applyTop ? bars.top : 0),
                    baseRight + bars.right,
                    baseBottom + (applyBottom ? bars.bottom : 0)
            );
            return insets;
        });
        ViewCompat.requestApplyInsets(view);
    }
}
