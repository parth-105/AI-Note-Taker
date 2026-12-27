package com.lecturepulse.app.ui.shared;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.TimeFormatter;
import com.lecturepulse.app.data.model.LectureModels;
import com.lecturepulse.app.databinding.ItemLectureCardBinding;
import com.lecturepulse.app.ui.common.BadgeHelper;

import java.util.Objects;

public class LectureCardAdapter extends ListAdapter<LectureModels.LectureDto, LectureCardAdapter.VH> {

    public interface Listener {
        void onOpen(@NonNull LectureModels.LectureDto lecture);
        default void onPrimaryAction(@NonNull LectureModels.LectureDto lecture) {}
        default void onProjector(@NonNull LectureModels.LectureDto lecture) {}
        default void onMore(@NonNull View anchor, @NonNull LectureModels.LectureDto lecture) {}
    }

    private final boolean facultyMode;
    private final Listener listener;

    public LectureCardAdapter(boolean facultyMode, @NonNull Listener listener) {
        super(DIFF);
        this.facultyMode = facultyMode;
        this.listener = listener;
    }

    private static final DiffUtil.ItemCallback<LectureModels.LectureDto> DIFF =
            new DiffUtil.ItemCallback<>() {
                @Override
                public boolean areItemsTheSame(@NonNull LectureModels.LectureDto a,
                                               @NonNull LectureModels.LectureDto b) {
                    return Objects.equals(a.id, b.id);
                }

                @Override
                public boolean areContentsTheSame(@NonNull LectureModels.LectureDto a,
                                                  @NonNull LectureModels.LectureDto b) {
                    return Objects.equals(a.title, b.title)
                            && Objects.equals(a.status, b.status)
                            && Objects.equals(a.topic, b.topic)
                            && a.studentCount == b.studentCount;
                }
            };

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(ItemLectureCardBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        holder.bind(getItem(position), facultyMode, listener);
    }

    static class VH extends RecyclerView.ViewHolder {
        private final ItemLectureCardBinding b;

        VH(ItemLectureCardBinding b) {
            super(b.getRoot());
            this.b = b;
            BadgeHelper.applyPressSpring(b.getRoot());
        }

        void bind(LectureModels.LectureDto lec, boolean faculty, Listener listener) {
            String status = lec.status != null ? lec.status : "DRAFT";
            b.tvTitle.setText(lec.title != null ? lec.title : "Untitled Lecture");
            b.tvSessionCode.setText(lec.sessionCode != null ? lec.sessionCode : "—");
            BadgeHelper.applyStatusBadge(b.tvStatus, status);
            int stripeAttr = lec.isActive() ? R.attr.cliColorLive
                    : lec.isDraft() ? R.attr.cliColorImportant
                    : lec.isEnded() ? R.attr.cliColorQuestion
                    : R.attr.cliColorNote;
            b.statusStripe.setBackgroundColor(MaterialColors.getColor(b.statusStripe, stripeAttr));
            BadgeHelper.tintStartIcon(b.tvSessionCode, R.drawable.ic_copy,
                    MaterialColors.getColor(b.tvSessionCode, com.google.android.material.R.attr.colorOnSurfaceVariant), 12);
            b.tvSessionCode.setOnClickListener(v -> {
                if (lec.sessionCode == null || lec.sessionCode.isEmpty()) return;
                ClipboardManager cm = (ClipboardManager) v.getContext().getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Session Code", lec.sessionCode));
                    Toast.makeText(v.getContext(), R.string.copied_code, Toast.LENGTH_SHORT).show();
                }
            });
            b.dotLive.setVisibility(lec.isActive() ? View.VISIBLE : View.GONE);
            b.dotLive.setPulsing(lec.isActive());

            String subject = nonEmpty(lec.subject, "General");
            String topic = nonEmpty(lec.topic, "");
            String time = TimeFormatter.formatShortDate(lec.startTime != null ? lec.startTime : lec.createdAt);
            StringBuilder meta = new StringBuilder(subject);
            if (!topic.isEmpty()) meta.append(" • ").append(topic);
            meta.append(" • ").append(lec.studentCount).append(" students");
            if (!"—".equals(time)) meta.append(" • ").append(time);
            b.tvMeta.setText(meta.toString());

            b.getRoot().setOnClickListener(v -> listener.onOpen(lec));

            if (faculty) {
                b.btnMore.setVisibility(View.VISIBLE);
                b.btnMore.setOnClickListener(v -> listener.onMore(v, lec));
                b.facultyActionsRow.setVisibility(View.VISIBLE);
                b.btnProjector.setOnClickListener(v -> listener.onProjector(lec));

                if (lec.isDraft()) {
                    b.btnPrimaryAction.setVisibility(View.VISIBLE);
                    b.btnPrimaryAction.setText("Start");
                    b.btnPrimaryAction.setIconResource(R.drawable.ic_play);
                    b.btnPrimaryAction.setOnClickListener(v -> listener.onPrimaryAction(lec));
                } else if (lec.isActive()) {
                    b.btnPrimaryAction.setVisibility(View.VISIBLE);
                    b.btnPrimaryAction.setText("End");
                    b.btnPrimaryAction.setIconResource(R.drawable.ic_stop);
                    b.btnPrimaryAction.setOnClickListener(v -> listener.onPrimaryAction(lec));
                } else {
                    b.btnPrimaryAction.setVisibility(View.GONE);
                }
            } else {
                b.btnMore.setVisibility(View.GONE);
                b.facultyActionsRow.setVisibility(View.GONE);
            }
        }

        private static String nonEmpty(@Nullable String s, String def) {
            return s == null || s.trim().isEmpty() ? def : s.trim();
        }
    }
}
