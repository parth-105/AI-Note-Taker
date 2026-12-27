package com.lecturepulse.app.ui.faculty;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.data.model.IntelligenceModels;
import com.lecturepulse.app.data.model.ObservationModels;
import com.lecturepulse.app.data.socket.SocketManager;
import com.lecturepulse.app.databinding.FragmentFacultyClustersBinding;
import com.lecturepulse.app.databinding.ItemClusterCardBinding;
import com.lecturepulse.app.ui.common.BadgeHelper;
import com.lecturepulse.app.ui.shared.ObservationAdapter;

import java.util.ArrayList;
import java.util.List;

public class FacultyClustersFragment extends Fragment implements SocketManager.LectureEventListener {

    private static final String ARG_LECTURE_ID = "lecture_id";
    private FragmentFacultyClustersBinding binding;
    private ObservationAdapter streamAdapter;
    private final List<ObservationModels.ObservationDto> obsList = new ArrayList<>();
    private String lectureId;

    public static FacultyClustersFragment newInstance(@NonNull String lectureId) {
        FacultyClustersFragment f = new FacultyClustersFragment();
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
        binding = FragmentFacultyClustersBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        lectureId = requireArguments().getString(ARG_LECTURE_ID, "");

        streamAdapter = new ObservationAdapter();
        binding.rvStream.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvStream.setAdapter(streamAdapter);
        binding.swipeRefresh.setOnRefreshListener(this::loadAll);

        LecturePulseApp.from(requireContext()).getSocketManager().addListener(this);
        loadAll();
    }

    private void loadAll() {
        LecturePulseApp app = LecturePulseApp.from(requireContext());
        app.getIntelligenceRepository().listClusters(lectureId)
                .observe(getViewLifecycleOwner(), res -> {
                    if (binding == null) return;
                    if (res.status == Resource.Status.LOADING) {
                        if (binding.clustersContainer.getChildCount() == 0) {
                            binding.skeletonClusters.getRoot().setVisibility(View.VISIBLE);
                        }
                        return;
                    }
                    binding.skeletonClusters.getRoot().setVisibility(View.GONE);
                    if (res.status == Resource.Status.SUCCESS && res.data != null) {
                        renderClusters(res.data);
                    }
                });
        app.getObservationRepository().listObservations(lectureId, null, null, null)
                .observe(getViewLifecycleOwner(), res -> {
                    if (binding == null || res.status == Resource.Status.LOADING) return;
                    binding.swipeRefresh.setRefreshing(false);
                    if (res.status == Resource.Status.SUCCESS && res.data != null) {
                        obsList.clear();
                        obsList.addAll(res.data);
                        streamAdapter.submitList(new ArrayList<>(obsList));
                        toggleStreamEmpty();
                    } else {
                        binding.emptyState.showError(res.message != null ? res.message : "Could not load stream",
                                v -> loadAll());
                    }
                });
    }

    private void toggleStreamEmpty() {
        if (binding == null) return;
        if (obsList.isEmpty()) {
            binding.emptyState.show(R.drawable.ic_illust_empty,
                    "No observations yet",
                    "As students submit signals, topic clusters and the live stream appear here.",
                    null, null);
        } else {
            binding.emptyState.hide();
        }
    }

    private void renderClusters(@NonNull List<IntelligenceModels.ObservationClusterDto> clusters) {
        if (binding == null) return;
        binding.clustersContainer.removeAllViews();
        binding.tvClusterCount.setText(clusters.size() + (clusters.size() == 1 ? " cluster" : " clusters"));
        if (clusters.isEmpty()) {
            TextView tv = new TextView(requireContext());
            tv.setText("Clusters form automatically as students post observations.");
            tv.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
            tv.setTextColor(MaterialColors.getColor(tv, com.google.android.material.R.attr.colorOnSurfaceVariant));
            int pad = Math.round(14 * getResources().getDisplayMetrics().density);
            tv.setPadding(pad, pad, pad, pad);
            tv.setBackgroundResource(R.drawable.bg_rounded_12);
            tv.setBackgroundTintList(ColorStateList.valueOf(MaterialColors.getColor(tv,
                    com.google.android.material.R.attr.colorSurfaceContainerLow)));
            binding.clustersContainer.addView(tv);
            return;
        }
        int maxParticipants = 1;
        for (IntelligenceModels.ObservationClusterDto c : clusters) {
            if (c.participantCount > maxParticipants) maxParticipants = c.participantCount;
        }

        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (IntelligenceModels.ObservationClusterDto c : clusters) {
            ItemClusterCardBinding cb = ItemClusterCardBinding.inflate(inflater, binding.clustersContainer, false);
            String category = c.category != null ? c.category : "TOPIC";
            BadgeHelper.applyTypeBadge(cb.tvCategoryBadge, category);
            int fg = MaterialColors.getColor(cb.getRoot(), BadgeHelper.typeFgAttr(category));
            BadgeHelper.tintStartIcon(cb.tvCategoryBadge, BadgeHelper.typeIconRes(category), fg, 12);

            int members = c.memberIds != null ? c.memberIds.size() : 0;
            cb.tvClusterMeta.setText(c.participantCount + " stu • " + members + " posts");
            cb.tvClusterLabel.setText(c.label != null ? c.label : "Untitled cluster");
            cb.progressStrength.setIndicatorColor(fg);
            cb.progressStrength.setTrackColor(MaterialColors.getColor(cb.getRoot(), BadgeHelper.typeBgAttr(category)));
            int pct = Math.max(8, Math.round((c.participantCount / (float) maxParticipants) * 100f));
            cb.progressStrength.setProgress(pct);
            binding.clustersContainer.addView(cb.getRoot());
        }
    }

    @Override
    public void onClustersUpdated(@NonNull String id, @NonNull List<IntelligenceModels.ObservationClusterDto> clusters) {
        if (lectureId.equals(id) && binding != null) {
            renderClusters(clusters);
        }
    }

    @Override
    public void onObservationNew(@NonNull ObservationModels.ObservationDto obs) {
        if (!lectureId.equals(obs.lectureId) || binding == null) return;
        String id = obs.getResolvedId();
        for (ObservationModels.ObservationDto e : obsList) {
            if (!id.isEmpty() && id.equals(e.getResolvedId())) return;
        }
        obsList.add(obs);
        streamAdapter.submitList(new ArrayList<>(obsList));
        toggleStreamEmpty();
    }

    @Override
    public void onDestroyView() {
        LecturePulseApp.from(requireContext()).getSocketManager().removeListener(this);
        super.onDestroyView();
        binding = null;
    }
}
