package com.lecturepulse.app.ui.shared;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.flexbox.FlexWrap;
import com.google.android.flexbox.FlexboxLayout;
import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.data.model.LearningGapModels;
import com.lecturepulse.app.databinding.FragmentLearningGapsBinding;
import com.lecturepulse.app.databinding.ItemGapCardBinding;
import com.lecturepulse.app.ui.common.BadgeHelper;

import java.util.List;

public class LearningGapsFragment extends Fragment {

    private static final String ARG_LECTURE_ID = "lecture_id";
    private static final String ARG_STUDENT_ID = "student_id";

    private FragmentLearningGapsBinding binding;
    private String lectureId;
    private String studentId;

    public static LearningGapsFragment newInstance(@NonNull String lectureId, @NonNull String studentIdOrMe) {
        LearningGapsFragment f = new LearningGapsFragment();
        Bundle args = new Bundle();
        args.putString(ARG_LECTURE_ID, lectureId);
        args.putString(ARG_STUDENT_ID, studentIdOrMe);
        f.setArguments(args);
        return f;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentLearningGapsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        lectureId = requireArguments().getString(ARG_LECTURE_ID, "");
        studentId = requireArguments().getString(ARG_STUDENT_ID, "me");
        binding.swipeRefresh.setOnRefreshListener(this::load);
        load();
    }

    private void load() {
        if (binding.content.getVisibility() != View.VISIBLE) {
            binding.skeleton.getRoot().setVisibility(View.VISIBLE);
        }
        binding.emptyState.hide();

        LecturePulseApp.from(requireContext()).getIntelligenceRepository()
                .getLearningGaps(studentId, lectureId)
                .observe(getViewLifecycleOwner(), res -> {
                    if (binding == null || res.status == Resource.Status.LOADING) return;
                    binding.skeleton.getRoot().setVisibility(View.GONE);
                    binding.swipeRefresh.setRefreshing(false);
                    if (res.status == Resource.Status.SUCCESS && res.data != null) {
                        render(res.data);
                    } else {
                        binding.content.setVisibility(View.GONE);
                        binding.emptyState.showError(res.message != null ? res.message : "Could not load gaps",
                                v -> load());
                    }
                });
    }

    private void render(@NonNull LearningGapModels.LearningGapsResponse data) {
        binding.content.setVisibility(View.VISIBLE);
        LearningGapModels.EvidenceProfileDto ep = data.evidenceProfile;
        binding.breakdownContainer.removeAllViews();
        if (ep != null) {
            if (ep.policy != null && !ep.policy.isEmpty()) {
                binding.tvPolicyBody.setText(ep.policy);
            }
            binding.tvUnderstandingClaim.setText("understandingClaim: "
                    + (ep.understandingClaim != null ? ep.understandingClaim : "not-assessed"));
            binding.tvParticipationCount.setText(String.valueOf(ep.participationCount));
            binding.tvDuplicateCount.setText(String.valueOf(ep.duplicateCount));

            boolean any = false;
            any |= addChipGroup("Covered", ep.topicsCovered, R.attr.cliColorExample, R.attr.cliColorExampleContainer);
            any |= addChipGroup("Marked Important", ep.topicsMarkedImportant, R.attr.cliColorImportant, R.attr.cliColorImportantContainer);
            any |= addChipGroup("Questioned", ep.topicsQuestioned, R.attr.cliColorQuestion, R.attr.cliColorQuestionContainer);
            any |= addChipGroup("Reported Confusing", ep.topicsReportedConfusing, R.attr.cliColorConfusion, R.attr.cliColorConfusionContainer);
            if (!any) {
                TextView empty = new TextView(requireContext());
                empty.setText("No personal observations recorded in this lecture yet.");
                empty.setTextColor(MaterialColors.getColor(empty, com.google.android.material.R.attr.colorOnSurfaceVariant));
                binding.breakdownContainer.addView(empty);
            }
        }

        binding.gapsContainer.removeAllViews();
        if (data.gaps == null || data.gaps.isEmpty()) {
            TextView none = new TextView(requireContext());
            none.setText("No high-participant clusters were missed.");
            int pad = Math.round(14 * getResources().getDisplayMetrics().density);
            none.setPadding(pad, pad, pad, pad);
            none.setBackgroundResource(R.drawable.bg_rounded_12);
            none.setBackgroundTintList(ColorStateList.valueOf(MaterialColors.getColor(none,
                    com.google.android.material.R.attr.colorSurfaceContainerLow)));
            none.setTextColor(MaterialColors.getColor(binding.gapsContainer, com.google.android.material.R.attr.colorOnSurfaceVariant));
            binding.gapsContainer.addView(none);
            return;
        }

        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (LearningGapModels.LearningGapDto g : data.gaps) {
            ItemGapCardBinding gb = ItemGapCardBinding.inflate(inflater, binding.gapsContainer, false);
            boolean isHigh = "high".equalsIgnoreCase(g.priority);
            int fg = MaterialColors.getColor(gb.getRoot(),
                    isHigh ? R.attr.cliColorConfusion : R.attr.cliColorImportant);
            int bg = MaterialColors.getColor(gb.getRoot(),
                    isHigh ? R.attr.cliColorConfusionContainer : R.attr.cliColorImportantContainer);

            gb.priorityStripe.setBackgroundColor(fg);
            gb.tvGapBadge.setText((isHigh ? "High priority" : "Medium priority") + " • " + g.participantCount + " stu");
            gb.tvGapBadge.setTextColor(fg);
            gb.tvGapBadge.setBackgroundTintList(ColorStateList.valueOf(bg));
            BadgeHelper.tintStartIcon(gb.tvGapBadge, isHigh ? R.drawable.ic_alert : R.drawable.ic_info, fg, 12);
            gb.tvGapLabel.setText(g.label != null ? g.label : "Topic cluster");
            gb.tvGapReason.setText(g.reason != null ? g.reason : "");
            binding.gapsContainer.addView(gb.getRoot());
        }
    }

    private boolean addChipGroup(@NonNull String title, @Nullable List<String> items, int fgAttr, int bgAttr) {
        if (items == null || items.isEmpty()) return false;
        float dp = getResources().getDisplayMetrics().density;
        int fg = MaterialColors.getColor(binding.breakdownContainer, fgAttr);
        int bg = MaterialColors.getColor(binding.breakdownContainer, bgAttr);

        TextView label = new TextView(requireContext());
        label.setText(title + " (" + items.size() + ")");
        label.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge);
        label.setTextColor(MaterialColors.getColor(binding.breakdownContainer, com.google.android.material.R.attr.colorOnSurface));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Math.round(8 * dp);
        llp.bottomMargin = Math.round(6 * dp);
        binding.breakdownContainer.addView(label, llp);

        FlexboxLayout flex = new FlexboxLayout(requireContext());
        flex.setFlexWrap(FlexWrap.WRAP);
        for (String item : items) {
            if (item == null || item.trim().isEmpty()) continue;
            TextView pill = new TextView(requireContext());
            pill.setText(item.trim());
            pill.setTextSize(12.5f);
            pill.setTextColor(fg);
            pill.setBackgroundResource(R.drawable.bg_pill);
            pill.setBackgroundTintList(ColorStateList.valueOf(bg));
            pill.setPadding(Math.round(11 * dp), Math.round(5 * dp), Math.round(11 * dp), Math.round(5 * dp));
            FlexboxLayout.LayoutParams flp = new FlexboxLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            flp.setMargins(0, 0, Math.round(6 * dp), Math.round(6 * dp));
            flex.addView(pill, flp);
        }
        binding.breakdownContainer.addView(flex);
        return true;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
