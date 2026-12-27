package com.lecturepulse.app.ui.common;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.R;

/**
 * Animated live dot used next to ACTIVE lecture badges and Socket.IO LIVE pills.
 */
public class PulsingDotView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int dotColor;
    private boolean pulsing = true;
    private float pulse = 0f;
    private ValueAnimator animator;

    public PulsingDotView(@NonNull Context context) {
        super(context);
        init();
    }

    public PulsingDotView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public PulsingDotView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        dotColor = MaterialColors.getColor(this, R.attr.cliColorLive);
    }

    public void setDotColor(int color) {
        this.dotColor = color;
        invalidate();
    }

    public void setPulsing(boolean pulsing) {
        this.pulsing = pulsing;
        if (pulsing && isAttachedToWindow() && getVisibility() == VISIBLE) {
            startAnim();
        } else {
            stopAnim();
            pulse = 0f;
            invalidate();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (pulsing && getVisibility() == VISIBLE) startAnim();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnim();
        super.onDetachedFromWindow();
    }

    private void startAnim() {
        if (animator != null && animator.isRunning()) return;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(1100L);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setRepeatMode(ValueAnimator.RESTART);
        animator.setInterpolator(new AccelerateDecelerateInterpolator());
        animator.addUpdateListener(a -> {
            pulse = (float) a.getAnimatedValue();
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
        float maxR = Math.min(cx, cy);
        float coreR = maxR * 0.48f;

        if (pulsing) {
            paint.setColor(dotColor);
            paint.setAlpha((int) ((1f - pulse) * 140));
            canvas.drawCircle(cx, cy, coreR + (maxR - coreR) * pulse, paint);
        }
        paint.setColor(dotColor);
        paint.setAlpha(255);
        canvas.drawCircle(cx, cy, coreR, paint);
    }
}
