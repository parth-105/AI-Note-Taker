package com.lecturepulse.app.ui.common;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.LineBackgroundSpan;
import android.text.style.ReplacementSpan;
import android.text.style.StyleSpan;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.noties.markwon.AbstractMarkwonPlugin;
import io.noties.markwon.Markwon;
import io.noties.markwon.core.MarkwonTheme;
import io.noties.markwon.ext.tables.TablePlugin;

/**
 * Renders Markdown cleanly (headings, bold, bullets, inline code, tables) and visually highlights
 * peer classroom signals (Confusion, Important, Question, Example), distinct student counts, and
 * slide page references using Light/Dark theme tokens.
 */
public final class MarkdownRenderer {

    private static final Pattern OBS_TAG_PATTERN = Pattern.compile(
            "\\[\\s*(?:OBSERVATION\\s*:\\s*)?(CONFUSION|IMPORTANT|QUESTION|EXAMPLE)(?:\\s*@\\s*([0-9:]+))?(?:\\s+PHOTO)?\\s*\\](?!\\()",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern PAGE_TAG_PATTERN = Pattern.compile(
            "\\[\\s*(?:MATERIAL\\s*:\\s*([^\\]]+?\\s+))?(p\\.\\s*\\d+(?:\\s*[-–,]\\s*(?:p\\.\\s*)?\\d+)*)\\s*\\](?!\\()",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern CLASSMATE_LEAD_PATTERN = Pattern.compile(
            "\\b((?:classmate(?:s|'s|s')?|peer)\\s+(?:confusion|important|question|example)(?:\\s*(?:&|and|/)\\s*(?:confusion|important|question|example|notes?))?)\\s*:",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern STUDENT_COUNT_PATTERN = Pattern.compile(
            "\\b(\\d+\\s+(?:distinct\\s+)?students?)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern LINE_CONFUSION = Pattern.compile(
            "\\bclassmate[s']?\\s+[^:\\n]{0,30}confus\\w*|\\[\\s*(?:observation\\s*:\\s*)?confusion(?:\\s*@\\s*[0-9:]+)?(?:\\s+photo)?\\s*\\]|\\bCONFUSION\\s*•\\s*[0-9:]+|\\breported confusion\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern LINE_IMPORTANT = Pattern.compile(
            "\\bclassmate[s']?\\s+[^:\\n]{0,30}important|\\[\\s*(?:observation\\s*:\\s*)?important(?:\\s*@\\s*[0-9:]+)?(?:\\s+photo)?\\s*\\]|\\bIMPORTANT\\s*•\\s*[0-9:]+|\\b(?:marked|flagged|emphasized)\\s+(?:as\\s+)?important\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern LINE_QUESTION = Pattern.compile(
            "\\bclassmate[s']?\\s+[^:\\n]{0,30}question|\\[\\s*(?:observation\\s*:\\s*)?question(?:\\s*@\\s*[0-9:]+)?(?:\\s+photo)?\\s*\\]|\\bQUESTION\\s*•\\s*[0-9:]+|\\basked independently\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern LINE_EXAMPLE = Pattern.compile(
            "\\bclassmate[s']?\\s+[^:\\n]{0,30}example|\\[\\s*(?:observation\\s*:\\s*)?example(?:\\s*@\\s*[0-9:]+)?(?:\\s+photo)?\\s*\\]|\\bEXAMPLE\\s*•\\s*[0-9:]+",
            Pattern.CASE_INSENSITIVE
    );

    private MarkdownRenderer() {
    }

    public static void render(@NonNull TextView target, @Nullable String markdown) {
        String content = markdown != null ? markdown : "";
        Context context = target.getContext();
        float density = context.getResources().getDisplayMetrics().density;

        int accent = MaterialColors.getColor(target, androidx.appcompat.R.attr.colorPrimary);
        int accentContainer = MaterialColors.getColor(target, com.google.android.material.R.attr.colorPrimaryContainer);
        int outline = MaterialColors.getColor(target, com.google.android.material.R.attr.colorOutlineVariant);
        int codeBg = MaterialColors.getColor(target, com.google.android.material.R.attr.colorSurfaceContainer);

        Markwon markwon = Markwon.builder(context)
                .usePlugin(TablePlugin.create(context))
                .usePlugin(new AbstractMarkwonPlugin() {
                    @Override
                    public void configureTheme(@NonNull MarkwonTheme.Builder builder) {
                        builder
                                .linkColor(accent)
                                .listItemColor(accent)
                                .blockMargin(Math.round(14 * density))
                                .headingBreakHeight(0)
                                .thematicBreakColor(outline)
                                .thematicBreakHeight(Math.max(1, Math.round(density)))
                                .codeBackgroundColor(codeBg)
                                .codeBlockBackgroundColor(codeBg)
                                .bulletWidth(Math.round(5 * density))
                                .blockQuoteColor(accent);
                    }
                })
                .build();

        Spanned parsed = markwon.toMarkdown(content);
        SpannableStringBuilder builder = new SpannableStringBuilder(parsed);
        applyInlineSignalPills(target, builder, density, accent, accentContainer);
        applyCalloutStrips(target, builder, density);
        markwon.setParsedMarkdown(target, builder);
    }

    @Nullable
    public static String detectClassmateSignal(@Nullable String line) {
        if (line == null) return null;
        String trimmed = line.trim();
        if (trimmed.isEmpty()) return null;
        if (LINE_CONFUSION.matcher(trimmed).find()) return "CONFUSION";
        if (LINE_IMPORTANT.matcher(trimmed).find()) return "IMPORTANT";
        if (LINE_QUESTION.matcher(trimmed).find()) return "QUESTION";
        if (LINE_EXAMPLE.matcher(trimmed).find()) return "EXAMPLE";
        return null;
    }

    @NonNull
    public static String formatSignalPillText(@NonNull String rawTag, @Nullable String timestamp) {
        String label = rawTag.trim().toUpperCase(Locale.US);
        if (timestamp != null && !timestamp.trim().isEmpty()) {
            return label + " • " + timestamp.trim();
        }
        return label;
    }

    private static void applyInlineSignalPills(@NonNull TextView target,
                                               @NonNull SpannableStringBuilder builder,
                                               float density,
                                               int primaryFg,
                                               int primaryBg) {
        // Collect inline tag replacements in ascending order, then apply in reverse to preserve offsets.
        List<PillReplacement> replacements = new ArrayList<>();
        String snapshot = builder.toString();

        Matcher obsMatcher = OBS_TAG_PATTERN.matcher(snapshot);
        while (obsMatcher.find()) {
            String tag = obsMatcher.group(1);
            String time = obsMatcher.group(2);
            if (tag == null) continue;
            String upper = tag.toUpperCase(Locale.US);
            int fg = MaterialColors.getColor(target, BadgeHelper.typeFgAttr(upper));
            int bg = MaterialColors.getColor(target, BadgeHelper.typeBgAttr(upper));
            String pillText = formatSignalPillText(upper, time);
            replacements.add(new PillReplacement(obsMatcher.start(), obsMatcher.end(), pillText, fg, bg, true, upper));
        }

        Matcher pageMatcher = PAGE_TAG_PATTERN.matcher(snapshot);
        while (pageMatcher.find()) {
            String matPrefix = pageMatcher.group(1);
            String pages = pageMatcher.group(2);
            if (pages == null) continue;
            String label = (matPrefix != null ? matPrefix.trim() + " " : "") + pages.replaceAll("\\s+", "");
            int softBg = ColorUtils.setAlphaComponent(primaryBg, 170);
            replacements.add(new PillReplacement(pageMatcher.start(), pageMatcher.end(), label, primaryFg, softBg, false, null));
        }

        replacements.sort((a, b) -> Integer.compare(b.start, a.start));
        int prevStart = Integer.MAX_VALUE;
        for (PillReplacement r : replacements) {
            if (r.end > prevStart) continue;
            prevStart = r.start;
            builder.replace(r.start, r.end, r.text);
            builder.setSpan(
                    new InlinePillSpan(r.fg, r.bg, density, r.bold, r.signal),
                    r.start,
                    r.start + r.text.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            );
        }
    }

    private static void applyCalloutStrips(@NonNull TextView target,
                                           @NonNull SpannableStringBuilder builder,
                                           float density) {
        String text = builder.toString();
        int len = text.length();
        int pos = 0;
        while (pos < len) {
            int lineEnd = text.indexOf('\n', pos);
            if (lineEnd == -1) lineEnd = len;
            if (lineEnd > pos) {
                String line = text.substring(pos, lineEnd);
                String signal = detectClassmateSignal(line);
                if (signal == null) {
                    signal = detectSignalFromPillSpans(builder, pos, lineEnd);
                }
                if (signal != null) {
                    int fg = MaterialColors.getColor(target, BadgeHelper.typeFgAttr(signal));
                    int rawBg = MaterialColors.getColor(target, BadgeHelper.typeBgAttr(signal));
                    int bg = ColorUtils.setAlphaComponent(rawBg, 155);
                    builder.setSpan(
                            new CalloutStripSpan(bg, fg, pos, lineEnd, density),
                            pos,
                            lineEnd,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    );
                    builder.setSpan(
                            new LeadingMarginSpan.Standard(Math.round(11 * density)),
                            pos,
                            lineEnd,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    );
                    highlightMatches(builder, line, pos, CLASSMATE_LEAD_PATTERN, fg);
                    highlightMatches(builder, line, pos, STUDENT_COUNT_PATTERN, fg);
                }
            }
            pos = lineEnd + 1;
        }
    }

    private static void highlightMatches(@NonNull Spannable builder,
                                         @NonNull String line,
                                         int offset,
                                         @NonNull Pattern pattern,
                                         int color) {
        Matcher m = pattern.matcher(line);
        while (m.find()) {
            int start = offset + m.start(1);
            int end = offset + m.end(1);
            if (end > start && end <= builder.length()) {
                builder.setSpan(new ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                builder.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
    }

    @Nullable
    private static String detectSignalFromPillSpans(@NonNull Spanned builder, int start, int end) {
        InlinePillSpan[] pills = builder.getSpans(start, end, InlinePillSpan.class);
        String best = null;
        for (InlinePillSpan pill : pills) {
            if (pill.signal == null) continue;
            if ("CONFUSION".equals(pill.signal)) return "CONFUSION";
            if ("IMPORTANT".equals(pill.signal) || best == null) best = pill.signal;
            else if ("QUESTION".equals(pill.signal) && "EXAMPLE".equals(best)) best = "QUESTION";
        }
        return best;
    }

    private static final class PillReplacement {
        final int start;
        final int end;
        final String text;
        final int fg;
        final int bg;
        final boolean bold;
        @Nullable final String signal;

        PillReplacement(int start, int end, String text, int fg, int bg, boolean bold, @Nullable String signal) {
            this.start = start;
            this.end = end;
            this.text = text;
            this.fg = fg;
            this.bg = bg;
            this.bold = bold;
            this.signal = signal;
        }
    }

    /**
     * Draws a compact rounded inline badge for [CONFUSION @ 03:19], [IMPORTANT @ 04:02], and [p.1].
     */
    private static final class InlinePillSpan extends ReplacementSpan {
        private final int fgColor;
        private final int bgColor;
        private final float hPad;
        private final float vPad;
        private final float radius;
        private final float sideMargin;
        private final boolean bold;
        @Nullable final String signal;
        private final RectF rect = new RectF();

        InlinePillSpan(int fgColor, int bgColor, float density, boolean bold, @Nullable String signal) {
            this.fgColor = fgColor;
            this.bgColor = bgColor;
            this.hPad = 5.5f * density;
            this.vPad = 1.5f * density;
            this.radius = 6f * density;
            this.sideMargin = 2f * density;
            this.bold = bold;
            this.signal = signal;
        }

        private float configurePaint(@NonNull Paint paint) {
            float origSize = paint.getTextSize();
            paint.setTextSize(origSize * 0.80f);
            paint.setTypeface(bold ? Typeface.create(paint.getTypeface(), Typeface.BOLD) : paint.getTypeface());
            return origSize;
        }

        @Override
        public int getSize(@NonNull Paint paint, CharSequence text, int start, int end,
                           @Nullable Paint.FontMetricsInt fm) {
            Typeface origType = paint.getTypeface();
            float origSize = configurePaint(paint);
            float width = paint.measureText(text, start, end) + (hPad * 2f) + (sideMargin * 2f);
            paint.setTextSize(origSize);
            paint.setTypeface(origType);
            return Math.round(width);
        }

        @Override
        public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end,
                         float x, int top, int y, int bottom, @NonNull Paint paint) {
            int origColor = paint.getColor();
            Typeface origType = paint.getTypeface();
            float origSize = configurePaint(paint);
            Paint.FontMetrics metrics = paint.getFontMetrics();
            float textWidth = paint.measureText(text, start, end);

            float pillLeft = x + sideMargin;
            float pillTop = y + metrics.ascent - vPad;
            float pillBottom = y + metrics.descent + vPad;
            float pillRight = pillLeft + textWidth + (hPad * 2f);
            rect.set(pillLeft, pillTop, pillRight, pillBottom);

            paint.setColor(bgColor);
            canvas.drawRoundRect(rect, radius, radius, paint);

            paint.setColor(fgColor);
            canvas.drawText(text, start, end, pillLeft + hPad, y, paint);

            paint.setColor(origColor);
            paint.setTextSize(origSize);
            paint.setTypeface(origType);
        }
    }

    /**
     * Draws a continuous semantic tinted strip with a crisp left accent bar behind peer-flagged
     * classmate bullets/paragraphs across all wrapped lines.
     */
    private static final class CalloutStripSpan implements LineBackgroundSpan {
        private final int bgColor;
        private final int barColor;
        private final int spanStart;
        private final int spanEnd;
        private final float barWidth;
        private final float cornerRadius;
        private final float vPad;
        private final RectF bgRect = new RectF();
        private final RectF barRect = new RectF();
        private final Path clipPath = new Path();

        CalloutStripSpan(int bgColor, int barColor, int spanStart, int spanEnd, float density) {
            this.bgColor = bgColor;
            this.barColor = barColor;
            this.spanStart = spanStart;
            this.spanEnd = spanEnd;
            this.barWidth = 3.5f * density;
            this.cornerRadius = 8f * density;
            this.vPad = 3f * density;
        }

        @Override
        public void drawBackground(@NonNull Canvas canvas, @NonNull Paint paint,
                                   int left, int right, int top, int baseline, int bottom,
                                   @NonNull CharSequence text, int start, int end, int lineNumber) {
            boolean isFirst = start <= spanStart;
            boolean isLast = end >= spanEnd;
            float drawTop = isFirst ? top - vPad : top;
            float drawBottom = isLast ? bottom + vPad : bottom;
            float rTop = isFirst ? cornerRadius : 0f;
            float rBot = isLast ? cornerRadius : 0f;

            int origColor = paint.getColor();
            bgRect.set(left, drawTop, right, drawBottom);
            float[] radii = new float[]{
                    rTop, rTop, rTop, rTop,
                    rBot, rBot, rBot, rBot
            };
            clipPath.reset();
            clipPath.addRoundRect(bgRect, radii, Path.Direction.CW);

            paint.setColor(bgColor);
            canvas.drawPath(clipPath, paint);

            canvas.save();
            canvas.clipPath(clipPath);
            barRect.set(left, drawTop, left + barWidth, drawBottom);
            paint.setColor(barColor);
            canvas.drawRect(barRect, paint);
            canvas.restore();

            paint.setColor(origColor);
        }
    }
}
