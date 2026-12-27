package com.lecturepulse.app.ui.faculty;

import android.animation.ValueAnimator;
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

import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.core.TimeFormatter;
import com.lecturepulse.app.data.model.IntelligenceModels;
import com.lecturepulse.app.data.socket.SocketManager;
import com.lecturepulse.app.databinding.FragmentFacultyOverviewBinding;
import com.lecturepulse.app.databinding.ItemInsightAlertBinding;
import com.lecturepulse.app.ui.common.BadgeHelper;

import java.util.List;

public class FacultyOverviewFragment extends Fragment implements SocketManager.LectureEventListener {

    private static final String ARG_LECTURE_ID = "lecture_id";
    private FragmentFacultyOverviewBinding binding;
    private String lectureId;

    public static FacultyOverviewFragment newInstance(@NonNull String lectureId) {
        FacultyOverviewFragment f = new FacultyOverviewFragment();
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
        binding = FragmentFacultyOverviewBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        lectureId = requireArguments().getString(ARG_LECTURE_ID, "");
        binding.swipeRefresh.setOnRefreshListener(this::loadAnalytics);
        LecturePulseApp.from(requireContext()).getSocketManager().addListener(this);
        loadAnalytics();
    }

    private void loadAnalytics() {
        LecturePulseApp.from(requireContext()).getIntelligenceRepository()
                .getAnalytics(lectureId, 60)
                .observe(getViewLifecycleOwner(), res -> {
                    if (binding == null) return;
                    if (res.status == Resource.Status.LOADING) {
                        if (binding.content.getVisibility() != View.VISIBLE) {
                            binding.skeleton.getRoot().setVisibility(View.VISIBLE);
                        }
                        return;
                    }
                    binding.skeleton.getRoot().setVisibility(View.GONE);
                    binding.swipeRefresh.setRefreshing(false);
                    if (res.status == Resource.Status.SUCCESS && res.data != null) {
                        binding.emptyState.hide();
                        binding.content.setVisibility(View.VISIBLE);
                        renderAnalytics(res.data);
                    } else {
                        binding.content.setVisibility(View.GONE);
                        binding.emptyState.showError(res.message != null ? res.message : "Could not load analytics",
                                v -> loadAnalytics());
                    }
                });
    }

    private void renderAnalytics(@NonNull IntelligenceModels.AnalyticsResponse data) {
        if (data.counts != null) {
            renderCounts(data.counts);
        }
        int rawTotal = data.statistics != null ? data.statistics.totalObservations : 0;
        binding.tvDualCountHint.setText("Active last 5m: " + data.activeParticipants
                + " • Raw submissions (incl. duplicates): " + rawTotal);
        binding.timelineChart.setBuckets(data.timeline);
        renderAlerts(data.insights);
    }

    private void renderCounts(@NonNull IntelligenceModels.FacultyCountsDto counts) {
        animateNumber(binding.tvKpiOnline, counts.onlineStudents);
        animateNumber(binding.tvKpiParticipants, counts.totalParticipants);
        animateNumber(binding.tvKpiObs, counts.totalObservations);
        animateNumber(binding.tvKpiConfusion, counts.getTypeCount("CONFUSION"));
        animateNumber(binding.tvKpiQuestions, counts.getTypeCount("QUESTION"));
    }

    private void renderAlerts(@Nullable List<IntelligenceModels.LectureInsightDto> insights) {
        if (binding == null) return;
        binding.alertsContainer.removeAllViews();
        if (insights == null || insights.isEmpty()) {
            TextView tv = new TextView(requireContext());
            tv.setText("No confusion spikes or repeated questions triggered yet.");
            tv.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
            tv.setTextColor(MaterialColors.getColor(tv, com.google.android.material.R.attr.colorOnSurfaceVariant));
            int pad = Math.round(14 * getResources().getDisplayMetrics().density);
            tv.setPadding(pad, pad, pad, pad);
            tv.setBackgroundResource(R.drawable.bg_rounded_12);
            tv.setBackgroundTintList(ColorStateList.valueOf(MaterialColors.getColor(tv,
                    com.google.android.material.R.attr.colorSurfaceContainerLow)));
            binding.alertsContainer.addView(tv);
            return;
        }
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (IntelligenceModels.LectureInsightDto ins : insights) {
            ItemInsightAlertBinding ab = ItemInsightAlertBinding.inflate(inflater, binding.alertsContainer, false);
            String type = ins.type != null ? ins.type : "INSIGHT";
            boolean isConfusion = "CONFUSION_SPIKE".equalsIgnoreCase(type);
            int fg = MaterialColors.getColor(ab.getRoot(),
                    isConfusion ? R.attr.cliColorConfusion : R.attr.cliColorImportant);
            int bg = MaterialColors.getColor(ab.getRoot(),
                    isConfusion ? R.attr.cliColorConfusionContainer : R.attr.cliColorImportantContainer);

            ab.alertStripe.setBackgroundColor(fg);
            ab.ivAlertIcon.setImageResource(isConfusion ? R.drawable.ic_alert : R.drawable.ic_help_circle);
            ab.ivAlertIcon.setImageTintList(ColorStateList.valueOf(fg));
            ab.ivAlertIcon.setBackgroundTintList(ColorStateList.valueOf(bg));

            int students = ins.evidence != null ? ins.evidence.participantCount : 0;
            ab.tvAlertBadge.setText(BadgeHelper.formatLabel(type) + " • " + students + " stu");
            ab.tvAlertBadge.setTextColor(fg);
            ab.tvAlertBadge.setBackgroundTintList(ColorStateList.valueOf(bg));

            if (ins.evidence != null && ins.evidence.elapsedSecRange != null) {
                ab.tvAlertRange.setText(TimeFormatter.formatElapsed(ins.evidence.elapsedSecRange.start)
                        + "–" + TimeFormatter.formatElapsed(ins.evidence.elapsedSecRange.end));
                ab.tvAlertRange.setVisibility(View.VISIBLE);
            } else {
                ab.tvAlertRange.setVisibility(View.GONE);
            }
            ab.tvAlertTitle.setText(ins.title != null ? ins.title : "Alert");
            ab.tvAlertDesc.setText(ins.description != null ? ins.description : "");
            binding.alertsContainer.addView(ab.getRoot());
        }
    }

    private void animateNumber(@NonNull TextView tv, int target) {
        int current = 0;
        try {
            current = Integer.parseInt(tv.getText().toString().trim());
        } catch (NumberFormatException ignored) {
            current = 0;
        }
        if (current == target) return;
        ValueAnimator anim = ValueAnimator.ofInt(current, target);
        anim.setDuration(280L);
        anim.addUpdateListener(a -> tv.setText(String.valueOf(a.getAnimatedValue())));
        anim.start();
    }

    @Override
    public void onFacultyCounts(@NonNull IntelligenceModels.FacultyCountsDto counts) {
        if (lectureId.equals(counts.lectureId) && binding != null) {
            renderCounts(counts);
        }
    }

    @Override
    public void onInsightsNew(@NonNull String id, @NonNull List<IntelligenceModels.LectureInsightDto> insights) {
        if (lectureId.equals(id) && binding != null) {
            // Full-list replacement matching backend deleteMany + insertMany semantics
            renderAlerts(insights);
            LecturePulseApp.from(requireContext()).getFeedbackManager().playAlert(binding.alertsContainer);
        }
    }

    @Override
    public void onDestroyView() {
        LecturePulseApp.from(requireContext()).getSocketManager().removeListener(this);
        super.onDestroyView();
        binding = null;
    }
}
