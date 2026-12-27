package com.lecturepulse.app.ui.common;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.R;

/**
 * Custom orbiting pulse loader used for AI RAG evidence search and collective note synthesis.
 * Replaces generic bare spinning ProgressBars.
 */
public class PulseOrbitLoaderView extends View {

    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator animator;
    private float phase = 0f;
    private int[] colors;

    public PulseOrbitLoaderView(@NonNull Context context) {
        super(context);
        init(context);
    }

    public PulseOrbitLoaderView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public PulseOrbitLoaderView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(@NonNull Context context) {
        int primary = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary);
        int question = MaterialColors.getColor(this, R.attr.cliColorQuestion);
        int important = MaterialColors.getColor(this, R.attr.cliColorImportant);
        int outline = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant);
        colors = new int[]{primary, question, important};

        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(dp(1.5f));
        ringPaint.setColor(outline);

        dotPaint.setStyle(Paint.Style.FILL);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startAnim();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnim();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            startAnim();
        } else {
            stopAnim();
        }
    }

    private void startAnim() {
        if (animator != null && animator.isRunning()) {
            return;
        }
        animator = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2.0));
        animator.setDuration(1400L);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    private void stopAnim() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float radius = Math.min(cx, cy) - dp(8f);
        if (radius <= 0f) {
            return;
        }

        // Subtle orbit ring
        canvas.drawCircle(cx, cy, radius, ringPaint);

        // Breathing core node
        float corePulse = 0.85f + 0.15f * (float) Math.sin(phase * 2.0);
        dotPaint.setColor(colors[0]);
        dotPaint.setAlpha(70);
        canvas.drawCircle(cx, cy, dp(8f) * corePulse, dotPaint);
        dotPaint.setAlpha(255);
        canvas.drawCircle(cx, cy, dp(4f) * corePulse, dotPaint);

        // Three orbiting semantic signal nodes
        for (int i = 0; i < 3; i++) {
            double angle = phase + i * (Math.PI * 2.0 / 3.0);
            float x = cx + (float) (Math.cos(angle) * radius);
            float y = cy + (float) (Math.sin(angle) * radius);
            float dotScale = 0.8f + 0.35f * (float) ((Math.sin(phase * 2.0 + i * 2.1) + 1.0) / 2.0);
            dotPaint.setColor(colors[i]);
            canvas.drawCircle(x, y, dp(4.5f) * dotScale, dotPaint);
        }
    }
}
