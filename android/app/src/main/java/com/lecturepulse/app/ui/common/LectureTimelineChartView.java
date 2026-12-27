package com.lecturepulse.app.ui.common;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.TimeFormatter;
import com.lecturepulse.app.data.model.IntelligenceModels;

import java.util.ArrayList;
import java.util.List;

/**
 * Native Canvas stacked minute-by-minute activity & confusion spike timeline chart
 * with interactive touch tooltips (no third-party charting dependencies).
 */
public class LectureTimelineChartView extends View {

    private final List<IntelligenceModels.TimelineBucketDto> buckets = new ArrayList<>();
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tooltipBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tooltipTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private int colorConfusion;
    private int colorQuestion;
    private int colorImportant;
    private int colorOther;
    private int selectedIndex = -1;
    private float animProgress = 1f;
    private ValueAnimator chartAnimator;

    public LectureTimelineChartView(@NonNull Context context) {
        super(context);
        init();
    }

    public LectureTimelineChartView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public LectureTimelineChartView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        colorConfusion = MaterialColors.getColor(this, R.attr.cliColorConfusion);
        colorQuestion = MaterialColors.getColor(this, R.attr.cliColorQuestion);
        colorImportant = MaterialColors.getColor(this, R.attr.cliColorImportant);
        colorOther = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary);

        int outline = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant);
        int onSurfaceVar = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant);
        int tooltipBg = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface);
        int tooltipFg = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface);

        gridPaint.setColor(outline);
        gridPaint.setStrokeWidth(dp(1f));

        labelPaint.setColor(onSurfaceVar);
        labelPaint.setTextSize(sp(10.5f));
        labelPaint.setTextAlign(Paint.Align.CENTER);

        tooltipBgPaint.setColor(tooltipBg);
        tooltipTextPaint.setColor(tooltipFg);
        tooltipTextPaint.setTextSize(sp(11f));
        tooltipTextPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setBuckets(@Nullable List<IntelligenceModels.TimelineBucketDto> items) {
        buckets.clear();
        if (items != null) {
            buckets.addAll(items);
        }
        selectedIndex = -1;
        if (chartAnimator != null) chartAnimator.cancel();
        chartAnimator = ValueAnimator.ofFloat(0f, 1f);
        chartAnimator.setDuration(420L);
        chartAnimator.setInterpolator(new DecelerateInterpolator());
        chartAnimator.addUpdateListener(a -> {
            animProgress = (float) a.getAnimatedValue();
            invalidate();
        });
        chartAnimator.start();
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private float sp(float v) {
        return android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics());
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float padTop = dp(32f);
        float padBottom = dp(26f);
        float padLeft = dp(28f);
        float padRight = dp(10f);
        float chartH = h - padTop - padBottom;
        float chartW = w - padLeft - padRight;

        // Baseline, mid & top gridlines
        float baseY = padTop + chartH;
        canvas.drawLine(padLeft, baseY, w - padRight, baseY, gridPaint);
        canvas.drawLine(padLeft, padTop + chartH / 2f, w - padRight, padTop + chartH / 2f, gridPaint);
        canvas.drawLine(padLeft, padTop, w - padRight, padTop, gridPaint);

        if (buckets.isEmpty() || chartH <= 0f || chartW <= 0f) {
            canvas.drawText("No activity buckets yet", w / 2f, padTop + chartH / 2f - dp(4f), labelPaint);
            return;
        }

        int maxCount = 1;
        for (IntelligenceModels.TimelineBucketDto b : buckets) {
            if (b.count > maxCount) maxCount = b.count;
        }

        // Y-axis ticks
        labelPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(String.valueOf(maxCount), padLeft - dp(6f), padTop + dp(4f), labelPaint);
        canvas.drawText(String.valueOf(Math.max(1, maxCount / 2)), padLeft - dp(6f), padTop + chartH / 2f + dp(4f), labelPaint);
        canvas.drawText("0", padLeft - dp(6f), baseY + dp(4f), labelPaint);
        labelPaint.setTextAlign(Paint.Align.CENTER);

        int n = buckets.size();
        float slotW = chartW / n;
        float barW = Math.min(dp(26f), Math.max(dp(6f), slotW * 0.62f));
        float labelStep = Math.max(1, n / 5);

        for (int i = 0; i < n; i++) {
            IntelligenceModels.TimelineBucketDto b = buckets.get(i);
            float cx = padLeft + slotW * (i + 0.5f);
            float left = cx - barW / 2f;
            float right = cx + barW / 2f;

            int confusion = b.typeCount("CONFUSION");
            int question = b.typeCount("QUESTION");
            int important = b.typeCount("IMPORTANT");
            int other = Math.max(0, b.count - confusion - question - important);

            float cursorY = baseY;
            float alphaScale = (selectedIndex == -1 || selectedIndex == i) ? 255 : 105;

            cursorY = drawSegment(canvas, left, right, cursorY, other, maxCount, chartH, colorOther, alphaScale);
            cursorY = drawSegment(canvas, left, right, cursorY, important, maxCount, chartH, colorImportant, alphaScale);
            cursorY = drawSegment(canvas, left, right, cursorY, question, maxCount, chartH, colorQuestion, alphaScale);
            drawSegment(canvas, left, right, cursorY, confusion, maxCount, chartH, colorConfusion, alphaScale);

            if (i % (int) labelStep == 0 || i == n - 1) {
                canvas.drawText(b.minute + "m", cx, baseY + dp(16f), labelPaint);
            }
        }

        if (selectedIndex >= 0 && selectedIndex < n) {
            IntelligenceModels.TimelineBucketDto sel = buckets.get(selectedIndex);
            String text = TimeFormatter.formatElapsed(sel.startSec)
                    + " • " + sel.count + " obs • " + sel.uniqueStudents + " stu";
            float tw = tooltipTextPaint.measureText(text) + dp(20f);
            float cx = padLeft + slotW * (selectedIndex + 0.5f);
            float boxLeft = Math.max(dp(4f), Math.min(w - tw - dp(4f), cx - tw / 2f));
            rect.set(boxLeft, dp(2f), boxLeft + tw, dp(24f));
            canvas.drawRoundRect(rect, dp(11f), dp(11f), tooltipBgPaint);
            canvas.drawText(text, rect.centerX(), rect.centerY() + dp(4f), tooltipTextPaint);
        }
    }

    private float drawSegment(Canvas canvas, float left, float right, float bottomY,
                              int count, int maxCount, float chartH, int color, float alpha) {
        if (count <= 0) return bottomY;
        float segH = Math.max(dp(3f), (count / (float) maxCount) * chartH * animProgress);
        barPaint.setColor(color);
        barPaint.setAlpha((int) alpha);
        rect.set(left, bottomY - segH, right, bottomY - dp(1f));
        canvas.drawRoundRect(rect, dp(5f), dp(5f), barPaint);
        return bottomY - segH;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (buckets.isEmpty()) return super.onTouchEvent(event);
        if (event.getAction() == MotionEvent.ACTION_DOWN || event.getAction() == MotionEvent.ACTION_MOVE) {
            float padLeft = dp(28f);
            float chartW = getWidth() - dp(38f);
            if (chartW > 0f) {
                int idx = (int) (((event.getX() - padLeft) / chartW) * buckets.size());
                idx = Math.max(0, Math.min(buckets.size() - 1, idx));
                if (idx != selectedIndex) {
                    selectedIndex = idx;
                    invalidate();
                }
            }
            return true;
        }
        return super.onTouchEvent(event);
    }
}
