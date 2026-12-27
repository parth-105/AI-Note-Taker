package com.lecturepulse.app.ui.common;

import android.content.Context;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.R;

import io.noties.markwon.AbstractMarkwonPlugin;
import io.noties.markwon.Markwon;
import io.noties.markwon.core.MarkwonTheme;
import io.noties.markwon.ext.tables.TablePlugin;

/**
 * Renders Markdown cleanly (headings, bold, bullets, inline code, tables) using theme-aware
 * Light/Dark colors on Collective Notes and AI Assistant answers.
 */
public final class MarkdownRenderer {

    private MarkdownRenderer() {
    }

    public static void render(@NonNull TextView target, @Nullable String markdown) {
        String content = markdown != null ? markdown : "";
        Context context = target.getContext();
        float density = context.getResources().getDisplayMetrics().density;

        int accent = MaterialColors.getColor(target, androidx.appcompat.R.attr.colorPrimary);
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

        markwon.setMarkdown(target, content);
    }
}
