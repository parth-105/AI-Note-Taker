package com.lecturepulse.app.ui.shared;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.TimeFormatter;
import com.lecturepulse.app.data.model.MaterialModels;
import com.lecturepulse.app.databinding.ItemMaterialCardBinding;

import java.util.Objects;

public class MaterialAdapter extends ListAdapter<MaterialModels.LectureMaterialDto, MaterialAdapter.VH> {

    public interface Listener {
        void onDownload(@NonNull MaterialModels.LectureMaterialDto item);
        void onDelete(@NonNull MaterialModels.LectureMaterialDto item);
    }

    private final boolean canDelete;
    private final Listener listener;

    public MaterialAdapter(boolean canDelete, @NonNull Listener listener) {
        super(DIFF);
        this.canDelete = canDelete;
        this.listener = listener;
    }

    private static final DiffUtil.ItemCallback<MaterialModels.LectureMaterialDto> DIFF =
            new DiffUtil.ItemCallback<>() {
                @Override
                public boolean areItemsTheSame(@NonNull MaterialModels.LectureMaterialDto a,
                                               @NonNull MaterialModels.LectureMaterialDto b) {
                    return Objects.equals(a.id, b.id);
                }

                @Override
                public boolean areContentsTheSame(@NonNull MaterialModels.LectureMaterialDto a,
                                                  @NonNull MaterialModels.LectureMaterialDto b) {
                    return Objects.equals(a.getDisplayName(), b.getDisplayName())
                            && Objects.equals(a.getExtractionStatus(), b.getExtractionStatus());
                }
            };

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(ItemMaterialCardBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        holder.bind(getItem(position), canDelete, listener);
    }

    static class VH extends RecyclerView.ViewHolder {
        private final ItemMaterialCardBinding b;
        private boolean expanded;

        VH(ItemMaterialCardBinding b) {
            super(b.getRoot());
            this.b = b;
        }

        void bind(MaterialModels.LectureMaterialDto m, boolean canDelete, Listener listener) {
            String fmt = m.format != null ? m.format.toUpperCase() : "FILE";
            boolean isPpt = fmt.startsWith("PPT");
            int fg = MaterialColors.getColor(b.getRoot(), isPpt ? R.attr.cliColorPptx : R.attr.cliColorPdf);
            int bg = MaterialColors.getColor(b.getRoot(), isPpt ? R.attr.cliColorPptxContainer : R.attr.cliColorPdfContainer);
            b.formatTile.setBackgroundTintList(ColorStateList.valueOf(bg));
            b.ivFormatIcon.setImageResource(isPpt ? R.drawable.ic_slides : R.drawable.ic_pdf);
            b.ivFormatIcon.setImageTintList(ColorStateList.valueOf(fg));
            b.tvFormatBadge.setText(fmt);
            b.tvFormatBadge.setTextColor(fg);
            b.tvMaterialName.setText(m.getDisplayName());

            String status = m.getExtractionStatus();
            int words = m.extraction != null ? m.extraction.wordCount : 0;
            String extra = "done".equalsIgnoreCase(status) ? words + " words indexed" : status;
            if ("error".equalsIgnoreCase(status) && m.getDisplayName().toLowerCase().endsWith(".ppt")) {
                extra = "legacy .ppt (use .pptx)";
            }
            b.tvMaterialMeta.setText(TimeFormatter.formatBytes(m.sizeBytes) + " • " + extra);

            b.btnDownload.setOnClickListener(v -> listener.onDownload(m));
            b.btnDelete.setVisibility(canDelete ? View.VISIBLE : View.GONE);
            b.btnDelete.setOnClickListener(v -> listener.onDelete(m));

            String preview = m.extraction != null ? m.extraction.fullText : null;
            if (preview != null && !preview.trim().isEmpty()) {
                b.tvPreview.setText(preview.trim());
                b.ivExpand.setVisibility(View.VISIBLE);
                b.ivExpand.setRotation(expanded ? 180f : 0f);
                b.tvPreview.setVisibility(expanded ? View.VISIBLE : View.GONE);
                b.getRoot().setOnClickListener(v -> {
                    expanded = !expanded;
                    b.tvPreview.setVisibility(expanded ? View.VISIBLE : View.GONE);
                    b.ivExpand.animate().rotation(expanded ? 180f : 0f).setDuration(180).start();
                    b.tvPreview.setMaxLines(expanded ? 12 : 4);
                });
            } else {
                b.ivExpand.setVisibility(View.GONE);
                b.tvPreview.setVisibility(View.GONE);
                b.getRoot().setOnClickListener(null);
            }
        }
    }
}
