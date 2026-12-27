package com.lecturepulse.app.ui.common;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.R;

/**
 * Applies semantic classroom signal colors, Lucide icons, labels, and status pill tints consistently.
 */
public final class BadgeHelper {

    private BadgeHelper() {
    }

    public static void applyTypeBadge(@NonNull TextView badge, @NonNull String rawType) {
        String type = rawType.toUpperCase();
        int fgAttr = typeFgAttr(type);
        int bgAttr = typeBgAttr(type);
        int fg = MaterialColors.getColor(badge, fgAttr);
        int bg = MaterialColors.getColor(badge, bgAttr);
        badge.setText(formatLabel(type));
        badge.setTextColor(fg);
        badge.setBackgroundTintList(ColorStateList.valueOf(bg));
    }

    public static int typeFgAttr(@NonNull String rawType) {
        switch (rawType.toUpperCase()) {
            case "CONFUSION":
            case "CONFUSION_SPIKE":
                return R.attr.cliColorConfusion;
            case "QUESTION":
            case "REPEATED_QUESTION":
                return R.attr.cliColorQuestion;
            case "IMPORTANT":
                return R.attr.cliColorImportant;
            case "EXAMPLE":
                return R.attr.cliColorExample;
            default:
                return R.attr.cliColorNote;
        }
    }

    public static int typeBgAttr(@NonNull String rawType) {
        switch (rawType.toUpperCase()) {
            case "CONFUSION":
            case "CONFUSION_SPIKE":
                return R.attr.cliColorConfusionContainer;
            case "QUESTION":
            case "REPEATED_QUESTION":
                return R.attr.cliColorQuestionContainer;
            case "IMPORTANT":
                return R.attr.cliColorImportantContainer;
            case "EXAMPLE":
                return R.attr.cliColorExampleContainer;
            default:
                return R.attr.cliColorNoteContainer;
        }
    }

    @DrawableRes
    public static int typeIconRes(@NonNull String rawType) {
        switch (rawType.toUpperCase()) {
            case "CONFUSION":
            case "CONFUSION_SPIKE":
                return R.drawable.ic_alert;
            case "QUESTION":
            case "REPEATED_QUESTION":
                return R.drawable.ic_help_circle;
            case "IMPORTANT":
                return R.drawable.ic_bookmark;
            case "EXAMPLE":
                return R.drawable.ic_lightbulb;
            case "IMAGE":
                return R.drawable.ic_camera;
            default:
                return R.drawable.ic_note;
        }
    }

    @NonNull
    public static String formatLabel(@NonNull String raw) {
        String lower = raw.replace('_', ' ').toLowerCase().trim();
        if (lower.isEmpty()) return "Note";
        StringBuilder out = new StringBuilder();
        boolean cap = true;
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (cap && Character.isLetter(c)) {
                out.append(Character.toUpperCase(c));
                cap = false;
            } else {
                out.append(c);
                cap = (c == ' ');
            }
        }
        return out.toString();
    }

    public static void tintStartIcon(@NonNull TextView view, @DrawableRes int iconRes, int color, int sizeDp) {
        Drawable d = ContextCompat.getDrawable(view.getContext(), iconRes);
        if (d == null) return;
        d = DrawableCompat.wrap(d.mutate());
        DrawableCompat.setTint(d, color);
        int px = Math.round(sizeDp * view.getResources().getDisplayMetrics().density);
        d.setBounds(0, 0, px, px);
        view.setCompoundDrawablesRelative(d, null, null, null);
        view.setCompoundDrawablePadding(Math.round(5 * view.getResources().getDisplayMetrics().density));
    }

    public static void applyStatusBadge(@NonNull TextView badge, @NonNull String rawStatus) {
        String status = rawStatus.toUpperCase();
        int fgAttr;
        int bgAttr;
        switch (status) {
            case "ACTIVE":
                fgAttr = R.attr.cliColorLive;
                bgAttr = R.attr.cliColorLiveContainer;
                break;
            case "DRAFT":
                fgAttr = R.attr.cliColorImportant;
                bgAttr = R.attr.cliColorImportantContainer;
                break;
            case "ENDED":
                fgAttr = R.attr.cliColorQuestion;
                bgAttr = R.attr.cliColorQuestionContainer;
                break;
            default:
                fgAttr = R.attr.cliColorNote;
                bgAttr = R.attr.cliColorNoteContainer;
                break;
        }
        badge.setText(status);
        badge.setTextColor(MaterialColors.getColor(badge, fgAttr));
        badge.setBackgroundTintList(ColorStateList.valueOf(MaterialColors.getColor(badge, bgAttr)));
    }

    public static void applyProviderBadge(@NonNull TextView badge, @NonNull String provider, @Nullable String model) {
        String label;
        int fgAttr;
        int bgAttr;
        if ("gemini".equalsIgnoreCase(provider)) {
            label = model != null && !model.isEmpty() ? "Gemini • " + shortModel(model) : "Gemini Cloud";
            fgAttr = androidx.appcompat.R.attr.colorPrimary;
            bgAttr = com.google.android.material.R.attr.colorPrimaryContainer;
        } else if ("cerebras".equalsIgnoreCase(provider)) {
            label = model != null && !model.isEmpty() ? "Cerebras • " + shortModel(model) : "Cerebras Cloud";
            fgAttr = R.attr.cliColorQuestion;
            bgAttr = R.attr.cliColorQuestionContainer;
        } else if ("groq".equalsIgnoreCase(provider)) {
            label = model != null && !model.isEmpty() ? "Groq • " + shortModel(model) : "Groq Cloud";
            fgAttr = androidx.appcompat.R.attr.colorPrimary;
            bgAttr = com.google.android.material.R.attr.colorPrimaryContainer;
        } else if ("local-transformers".equalsIgnoreCase(provider)) {
            label = "Local AI";
            fgAttr = R.attr.cliColorExample;
            bgAttr = R.attr.cliColorExampleContainer;
        } else {
            label = "Evidence Fallback";
            fgAttr = R.attr.cliColorNote;
            bgAttr = R.attr.cliColorNoteContainer;
        }
        badge.setText(label);
        int fg = MaterialColors.getColor(badge, fgAttr);
        badge.setTextColor(fg);
        badge.setBackgroundTintList(ColorStateList.valueOf(MaterialColors.getColor(badge, bgAttr)));
        tintStartIcon(badge, R.drawable.ic_auto_awesome, fg, 12);
    }

    public static void applyPressSpring(@NonNull View view) {
        view.setOnTouchListener((v, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start();
            } else if (event.getAction() == android.view.MotionEvent.ACTION_UP
                    || event.getAction() == android.view.MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
            }
            return false;
        });
    }

    private static String shortModel(String model) {
        int slash = model.lastIndexOf('/');
        return slash >= 0 && slash < model.length() - 1 ? model.substring(slash + 1) : model;
    }

    public static int resolveColor(@NonNull Context context, int attr) {
        return MaterialColors.getColor(context, attr, 0);
    }
}
