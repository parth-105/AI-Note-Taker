package com.lecturepulse.app.ui.shared;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.TimeFormatter;
import com.lecturepulse.app.data.model.ObservationModels;
import com.lecturepulse.app.databinding.ItemObservationCardBinding;
import com.lecturepulse.app.ui.common.BadgeHelper;
import com.lecturepulse.app.ui.common.ImageZoomActivity;

import java.util.Objects;

public class ObservationAdapter extends ListAdapter<ObservationModels.ObservationDto, ObservationAdapter.VH> {

    public ObservationAdapter() {
        super(DIFF);
    }

    private static final DiffUtil.ItemCallback<ObservationModels.ObservationDto> DIFF =
            new DiffUtil.ItemCallback<>() {
                @Override
                public boolean areItemsTheSame(@NonNull ObservationModels.ObservationDto a,
                                               @NonNull ObservationModels.ObservationDto b) {
                    return Objects.equals(a.getResolvedId(), b.getResolvedId());
                }

                @Override
                public boolean areContentsTheSame(@NonNull ObservationModels.ObservationDto a,
                                                  @NonNull ObservationModels.ObservationDto b) {
                    return Objects.equals(a.getResolvedType(), b.getResolvedType())
                            && Objects.equals(a.text, b.text)
                            && Objects.equals(a.ocrText, b.ocrText)
                            && a.hasImage() == b.hasImage()
                            && a.isDuplicate == b.isDuplicate;
                }
            };

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(ItemObservationCardBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        holder.bind(getItem(position));
    }

    static class VH extends RecyclerView.ViewHolder {
        private final ItemObservationCardBinding b;

        VH(ItemObservationCardBinding b) {
            super(b.getRoot());
            this.b = b;
        }

        void bind(ObservationModels.ObservationDto obs) {
            String resolvedType = obs.getResolvedType();
            BadgeHelper.applyTypeBadge(b.tvObsType, resolvedType);
            int fg = MaterialColors.getColor(b.tvObsType, BadgeHelper.typeFgAttr(resolvedType));
            b.typeAccentStripe.setBackgroundColor(fg);
            BadgeHelper.tintStartIcon(b.tvObsType, BadgeHelper.typeIconRes(resolvedType), fg, 12);
            boolean showPhotoBadge = obs.hasImage() && !"IMAGE".equalsIgnoreCase(resolvedType);
            b.tvPhotoBadge.setVisibility(showPhotoBadge ? View.VISIBLE : View.GONE);
            BadgeHelper.tintStartIcon(b.tvPhotoBadge, R.drawable.ic_camera,
                    MaterialColors.getColor(b.tvPhotoBadge, com.google.android.material.R.attr.colorOnSurfaceVariant), 11);
            b.tvElapsed.setText(TimeFormatter.formatElapsed(obs.elapsedSec));
            b.tvDuplicate.setVisibility(obs.isDuplicate ? View.VISIBLE : View.GONE);

            if (obs.text != null && !obs.text.trim().isEmpty()) {
                b.tvObsText.setVisibility(View.VISIBLE);
                b.tvObsText.setText(obs.text.trim());
            } else {
                b.tvObsText.setVisibility(View.GONE);
            }

            if (obs.hasImage()) {
                String resolved = LecturePulseApp.from(b.getRoot().getContext())
                        .getApiClient().resolveMediaUrl(obs.image.url);
                b.thumbContainer.setVisibility(View.VISIBLE);
                Glide.with(b.ivThumb)
                        .load(resolved)
                        .centerCrop()
                        .into(b.ivThumb);
                b.thumbContainer.setOnClickListener(v -> {
                    if (resolved != null) {
                        String cap = obs.hasOcrText() ? obs.ocrText : obs.text;
                        v.getContext().startActivity(ImageZoomActivity.createIntent(v.getContext(), resolved, cap));
                    }
                });
            } else {
                b.thumbContainer.setVisibility(View.GONE);
            }

            if (obs.hasOcrText()) {
                b.ocrCallout.setVisibility(View.VISIBLE);
                String conf = (obs.image != null && obs.image.ocrConfidence != null)
                        ? " • " + Math.round(obs.image.ocrConfidence) + "%"
                        : "";
                b.tvOcrLabel.setText("OCR Extracted Text" + conf);
                b.tvOcrText.setText(obs.ocrText.trim());
            } else {
                b.ocrCallout.setVisibility(View.GONE);
            }
        }
    }
}
