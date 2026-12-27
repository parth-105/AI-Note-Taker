package com.lecturepulse.app.ui.shared;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.core.TimeFormatter;
import com.lecturepulse.app.core.Validators;
import com.lecturepulse.app.data.model.AiNoteModels;
import com.lecturepulse.app.databinding.FragmentAiAssistantBinding;
import com.lecturepulse.app.databinding.ItemEvidenceCitationBinding;
import com.lecturepulse.app.ui.common.BadgeHelper;
import com.lecturepulse.app.ui.common.MarkdownRenderer;

import java.util.Locale;

public class AiAssistantFragment extends Fragment {

    private static final String ARG_LECTURE_ID = "lecture_id";
    private FragmentAiAssistantBinding binding;
    private String lectureId;
    private String lastAnswerRaw = "";

    public static AiAssistantFragment newInstance(@NonNull String lectureId) {
        AiAssistantFragment f = new AiAssistantFragment();
        Bundle args = new Bundle();
        args.putString(ARG_LECTURE_ID, lectureId);
        f.setArguments(args);
        return f;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentAiAssistantBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        lectureId = requireArguments().getString(ARG_LECTURE_ID, "");

        binding.chipPrompt1.setOnClickListener(v -> usePrompt("What topics are confusing right now?"));
        binding.chipPrompt2.setOnClickListener(v -> usePrompt("Summarize the uploaded slides"));
        binding.chipPrompt3.setOnClickListener(v -> usePrompt("List repeated student questions"));
        binding.chipPrompt4.setOnClickListener(v -> usePrompt("What did classmates mark as important?"));
        binding.btnAsk.setOnClickListener(v -> ask());
        binding.btnCopyAnswer.setOnClickListener(v -> {
            if (lastAnswerRaw.isEmpty()) return;
            ClipboardManager cm = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("AI Answer", lastAnswerRaw));
                Toast.makeText(requireContext(), "Answer copied", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void usePrompt(@NonNull String prompt) {
        LecturePulseApp.from(requireContext()).getFeedbackManager().hapticTick(binding.btnAsk);
        binding.etQuestion.setText(prompt);
        ask();
    }

    private void ask() {
        String q = binding.etQuestion.getText() != null ? binding.etQuestion.getText().toString().trim() : "";
        if (!Validators.isValidQuestion(q)) {
            binding.tvError.setText("Enter a question between 1 and 500 characters.");
            binding.tvError.setVisibility(View.VISIBLE);
            return;
        }
        binding.tvError.setVisibility(View.GONE);
        binding.cardAnswer.setVisibility(View.GONE);
        binding.tvEvidenceHeader.setVisibility(View.GONE);
        binding.evidenceContainer.removeAllViews();
        binding.thinkingState.setVisibility(View.VISIBLE);
        binding.btnAsk.setEnabled(false);

        LecturePulseApp app = LecturePulseApp.from(requireContext());
        app.getAiNoteRepository().queryAi(lectureId, q).observe(getViewLifecycleOwner(), res -> {
            if (res.status == Resource.Status.LOADING || binding == null) return;
            binding.thinkingState.setVisibility(View.GONE);
            binding.btnAsk.setEnabled(true);

            if (res.status == Resource.Status.SUCCESS && res.data != null) {
                app.getFeedbackManager().playSuccess(binding.btnAsk);
                renderAnswer(res.data);
            } else {
                binding.tvError.setText(res.message != null ? res.message : "AI query failed");
                binding.tvError.setVisibility(View.VISIBLE);
            }
        });
    }

    private void renderAnswer(@NonNull AiNoteModels.AiQueryResponse data) {
        binding.cardAnswer.setVisibility(View.VISIBLE);
        BadgeHelper.applyProviderBadge(
                binding.tvProviderBadge,
                data.provider != null ? data.provider : "evidence-fallback",
                data.model);
        if ("evidence-fallback".equals(data.provider) && data.generationError != null && !data.generationError.trim().isEmpty()) {
            binding.tvFallbackNotice.setText("Cloud AI unavailable — showing cleaned lecture evidence (" + data.generationError.trim() + ")");
            binding.tvFallbackNotice.setVisibility(View.VISIBLE);
        } else {
            binding.tvFallbackNotice.setVisibility(View.GONE);
        }
        lastAnswerRaw = data.answer != null ? data.answer : "No answer returned.";
        MarkdownRenderer.render(binding.tvAnswer, lastAnswerRaw);

        AiNoteModels.AiEvidenceDto ev = data.evidence;
        if (ev == null) return;

        binding.tvEvidenceCounts.setText(ev.observationCount + " obs • " + ev.materialChunkCount + " slides");
        boolean hasItems = (ev.observations != null && !ev.observations.isEmpty())
                || (ev.materials != null && !ev.materials.isEmpty());
        binding.tvEvidenceHeader.setVisibility(hasItems ? View.VISIBLE : View.GONE);

        LayoutInflater inflater = LayoutInflater.from(requireContext());
        if (ev.observations != null) {
            for (AiNoteModels.AiEvidenceObservationDto o : ev.observations) {
                String type = o.getResolvedType() != null ? o.getResolvedType() : "OBS";
                String body = o.text != null && !o.text.isEmpty() ? o.text : (o.ocrText != null ? o.ocrText : "");
                String header = BadgeHelper.formatLabel(type) + " • " + TimeFormatter.formatElapsed(o.elapsedSec);
                int fg = MaterialColors.getColor(binding.evidenceContainer, BadgeHelper.typeFgAttr(type));
                int bg = MaterialColors.getColor(binding.evidenceContainer, BadgeHelper.typeBgAttr(type));
                addEvidenceCard(inflater, BadgeHelper.typeIconRes(type), fg, bg, header, o.score, body);
            }
        }
        if (ev.materials != null) {
            int fg = MaterialColors.getColor(binding.evidenceContainer, androidx.appcompat.R.attr.colorPrimary);
            int bg = MaterialColors.getColor(binding.evidenceContainer, com.google.android.material.R.attr.colorPrimaryContainer);
            for (AiNoteModels.AiEvidenceMaterialDto m : ev.materials) {
                String header = m.materialName + " • p." + m.pageIndex;
                addEvidenceCard(inflater, R.drawable.ic_slides, fg, bg, header, m.score, m.text != null ? m.text : "");
            }
        }
    }

    private void addEvidenceCard(LayoutInflater inflater, int iconRes, int fg, int bg,
                                 String header, double score, String body) {
        ItemEvidenceCitationBinding eb = ItemEvidenceCitationBinding.inflate(inflater, binding.evidenceContainer, false);
        eb.ivEvIcon.setImageResource(iconRes);
        eb.ivEvIcon.setImageTintList(ColorStateList.valueOf(fg));
        eb.ivEvIcon.setBackgroundTintList(ColorStateList.valueOf(bg));
        eb.tvEvHeader.setText(header);
        eb.tvEvScore.setText(String.format(Locale.US, "%.2f", score));
        String cleaned = body != null ? body.trim() : "";
        eb.tvEvBody.setText(cleaned);
        boolean isLong = cleaned.length() > 180 || cleaned.split("\n", -1).length > 4;
        if (isLong) {
            eb.tvEvBody.setMaxLines(4);
            eb.tvEvToggle.setVisibility(View.VISIBLE);
            eb.tvEvToggle.setText("Show more");
            eb.getRoot().setOnClickListener(v -> {
                boolean collapsed = eb.tvEvBody.getMaxLines() <= 4;
                eb.tvEvBody.setMaxLines(collapsed ? Integer.MAX_VALUE : 4);
                eb.tvEvToggle.setText(collapsed ? "Show less" : "Show more");
            });
        } else {
            eb.tvEvBody.setMaxLines(Integer.MAX_VALUE);
            eb.tvEvToggle.setVisibility(View.GONE);
        }
        binding.evidenceContainer.addView(eb.getRoot());
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
