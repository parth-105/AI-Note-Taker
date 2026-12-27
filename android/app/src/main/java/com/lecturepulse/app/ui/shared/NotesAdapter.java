package com.lecturepulse.app.ui.shared;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.lecturepulse.app.core.TimeFormatter;
import com.lecturepulse.app.data.model.AiNoteModels;
import com.lecturepulse.app.databinding.ItemNoteCardBinding;
import com.lecturepulse.app.ui.common.BadgeHelper;
import com.lecturepulse.app.ui.common.MarkdownRenderer;

import java.util.List;
import java.util.Objects;

public class NotesAdapter extends ListAdapter<AiNoteModels.SynthesizedNoteDto, NotesAdapter.VH> {

    public NotesAdapter() {
        super(DIFF);
    }

    private static final DiffUtil.ItemCallback<AiNoteModels.SynthesizedNoteDto> DIFF =
            new DiffUtil.ItemCallback<>() {
                @Override
                public boolean areItemsTheSame(@NonNull AiNoteModels.SynthesizedNoteDto a,
                                               @NonNull AiNoteModels.SynthesizedNoteDto b) {
                    return Objects.equals(a.id, b.id);
                }

                @Override
                public boolean areContentsTheSame(@NonNull AiNoteModels.SynthesizedNoteDto a,
                                                  @NonNull AiNoteModels.SynthesizedNoteDto b) {
                    String errA = a.generation != null ? a.generation.generationError : null;
                    String errB = b.generation != null ? b.generation.generationError : null;
                    return Objects.equals(a.summary, b.summary) && Objects.equals(errA, errB);
                }
            };

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(ItemNoteCardBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        holder.bind(getItem(position));
    }

    static class VH extends RecyclerView.ViewHolder {
        private final ItemNoteCardBinding b;

        VH(ItemNoteCardBinding b) {
            super(b.getRoot());
            this.b = b;
        }

        void bind(AiNoteModels.SynthesizedNoteDto note) {
            String provider = note.generation != null && note.generation.provider != null
                    ? note.generation.provider : "evidence-fallback";
            String model = note.generation != null ? note.generation.model : null;
            BadgeHelper.applyProviderBadge(b.tvProvider, provider, model);
            String genError = note.generation != null ? note.generation.generationError : null;
            if ("evidence-fallback".equalsIgnoreCase(provider) && genError != null && !genError.trim().isEmpty()) {
                b.tvFallbackNotice.setVisibility(View.VISIBLE);
                b.tvFallbackNotice.setText("Cloud AI fallback: " + genError.trim());
            } else {
                b.tvFallbackNotice.setVisibility(View.GONE);
            }
            b.tvDate.setText(TimeFormatter.formatShortDate(note.createdAt));
            b.tvNoteTitle.setText(note.title != null ? note.title : "Collective Class Note");
            MarkdownRenderer.render(b.tvSummary, note.summary != null ? note.summary : "");

            StringBuilder sb = new StringBuilder();
            if (note.sections != null) {
                appendSection(sb, "Important Points", note.sections.importantPoints);
                appendSection(sb, "Common Questions", note.sections.commonQuestions);
                appendSection(sb, "Confusion Points", note.sections.confusionPoints);
                appendSection(sb, "Covered Topics", note.sections.coveredTopics);
            }
            if (sb.length() > 0) {
                b.tvSections.setVisibility(View.VISIBLE);
                b.tvSections.setText(sb.toString().trim());
            } else {
                b.tvSections.setVisibility(View.GONE);
            }

            int obsCount = note.generation != null ? note.generation.evidenceObservationCount : 0;
            int clusterCount = note.evidenceClusters != null ? note.evidenceClusters.size() : 0;
            int pagesCovered = note.generation != null ? note.generation.materialPagesCovered : 0;
            int pagesTotal = note.generation != null ? note.generation.materialPagesTotal : 0;
            String pagePrefix = pagesTotal > 0 ? (pagesCovered + "/" + pagesTotal + " pages • ") : "";
            b.tvClusterMeta.setText(pagePrefix + obsCount + " obs • " + clusterCount
                    + " clusters • Notes do not prove understanding.");
            b.btnCopyNote.setOnClickListener(v -> {
                String copyText = (note.title != null ? note.title + "\n\n" : "")
                        + (note.summary != null ? note.summary + "\n\n" : "")
                        + sb.toString().trim();
                ClipboardManager cm = (ClipboardManager) v.getContext().getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Collective Note", copyText.trim()));
                    Toast.makeText(v.getContext(), "Note copied", Toast.LENGTH_SHORT).show();
                }
            });
        }

        private static void appendSection(StringBuilder sb, String title, List<String> items) {
            if (items == null || items.isEmpty()) return;
            sb.append(title).append(":\n");
            for (String item : items) {
                if (item != null && !item.trim().isEmpty()) {
                    sb.append("• ").append(item.trim()).append("\n");
                }
            }
            sb.append("\n");
        }
    }
}
