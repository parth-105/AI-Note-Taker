package com.lecturepulse.app.ui.faculty;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.data.model.LectureModels;
import com.lecturepulse.app.databinding.FragmentFacultyHomeBinding;
import com.lecturepulse.app.ui.common.AvatarHelper;
import com.lecturepulse.app.ui.shared.LectureCardAdapter;

import java.util.List;

public class FacultyHomeFragment extends Fragment {

    private FragmentFacultyHomeBinding binding;
    private LectureCardAdapter adapter;
    @Nullable private String activeFilter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentFacultyHomeBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        String name = LecturePulseApp.from(requireContext()).getSessionStore().getUserName();
        AvatarHelper.bind(binding.tvAvatar, name);

        adapter = new LectureCardAdapter(true, new LectureCardAdapter.Listener() {
            @Override
            public void onOpen(@NonNull LectureModels.LectureDto lec) {
                startActivity(FacultyLectureActivity.createIntent(requireContext(), lec.id, lec.title, lec.topic));
            }

            @Override
            public void onPrimaryAction(@NonNull LectureModels.LectureDto lec) {
                if (lec.isDraft()) startLecture(lec);
                else if (lec.isActive()) endLecture(lec);
            }

            @Override
            public void onProjector(@NonNull LectureModels.LectureDto lec) {
                startActivity(ProjectorCodeActivity.createIntent(requireContext(), lec.title, lec.sessionCode));
            }

            @Override
            public void onMore(@NonNull View anchor, @NonNull LectureModels.LectureDto lec) {
                showMoreMenu(anchor, lec);
            }
        });

        binding.rvLectures.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvLectures.setAdapter(adapter);
        binding.swipeRefresh.setOnRefreshListener(this::loadLectures);

        binding.chipFilters.setOnCheckedStateChangeListener((group, ids) -> {
            if (ids.isEmpty()) return;
            LecturePulseApp.from(requireContext()).getFeedbackManager().hapticTick(group);
            int id = ids.get(0);
            if (id == R.id.chipActive) activeFilter = "ACTIVE";
            else if (id == R.id.chipDraft) activeFilter = "DRAFT";
            else if (id == R.id.chipEnded) activeFilter = "ENDED";
            else if (id == R.id.chipArchived) activeFilter = "ARCHIVED";
            else activeFilter = null;
            loadLectures();
        });

        binding.fabCreate.setOnClickListener(v ->
                LectureFormBottomSheet.forCreate(this::loadLectures)
                        .show(getChildFragmentManager(), "create_lecture"));

        loadLectures();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (binding != null) loadLectures();
    }

    private void loadLectures() {
        LecturePulseApp.from(requireContext()).getLectureRepository()
                .listLectures(activeFilter)
                .observe(getViewLifecycleOwner(), res -> {
                    if (binding == null) return;
                    if (res.status == Resource.Status.LOADING) {
                        if (adapter.getItemCount() == 0) binding.skeleton.getRoot().setVisibility(View.VISIBLE);
                        return;
                    }
                    binding.skeleton.getRoot().setVisibility(View.GONE);
                    binding.swipeRefresh.setRefreshing(false);
                    if (res.status == Resource.Status.SUCCESS && res.data != null) {
                        List<LectureModels.LectureDto> items = res.data;
                        adapter.submitList(items);
                        if (activeFilter == null) {
                            int live = 0, draft = 0;
                            for (LectureModels.LectureDto lec : items) {
                                if (lec.isActive()) live++;
                                else if (lec.isDraft()) draft++;
                            }
                            binding.tvStatLive.setText(live + " Live");
                            binding.tvStatDraft.setText(draft + " Draft");
                            binding.tvStatTotal.setText(items.size() + " Total");
                        }
                        if (items.isEmpty()) {
                            binding.emptyState.show(R.drawable.ic_illust_empty,
                                    "No lectures found",
                                    "Tap New Lecture to create a session and project its CLI-XXXX code.",
                                    null, null);
                        } else {
                            binding.emptyState.hide();
                        }
                    } else {
                        binding.emptyState.showError(res.message != null ? res.message : "Could not load lectures",
                                v -> loadLectures());
                    }
                });
    }

    private void showMoreMenu(@NonNull View anchor, @NonNull LectureModels.LectureDto lec) {
        PopupMenu menu = new PopupMenu(requireContext(), anchor);
        if (lec.isDraft() || lec.isActive()) {
            menu.getMenu().add(0, 1, 0, "Edit details");
        }
        if (lec.isDraft() || lec.isEnded()) {
            menu.getMenu().add(0, 2, 1, "Archive");
        }
        if (lec.isDraft()) {
            menu.getMenu().add(0, 3, 2, "Delete draft");
        }
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                LectureFormBottomSheet.forEdit(lec, this::loadLectures)
                        .show(getChildFragmentManager(), "edit_lecture");
            } else if (item.getItemId() == 2) {
                archiveLecture(lec);
            } else if (item.getItemId() == 3) {
                confirmDelete(lec);
            }
            return true;
        });
        menu.show();
    }

    private void startLecture(@NonNull LectureModels.LectureDto lec) {
        LecturePulseApp app = LecturePulseApp.from(requireContext());
        app.getLectureRepository().startLecture(lec.id).observe(getViewLifecycleOwner(), res -> {
            if (res.status == Resource.Status.SUCCESS) {
                app.getFeedbackManager().playJoin(binding.fabCreate);
                loadLectures();
            } else if (res.status == Resource.Status.ERROR) {
                Toast.makeText(requireContext(), res.message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void endLecture(@NonNull LectureModels.LectureDto lec) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("End live lecture?")
                .setMessage("Students won't be able to post new observations after ending \"" + lec.title + "\".")
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton("End Lecture", (d, w) ->
                        LecturePulseApp.from(requireContext()).getLectureRepository()
                                .endLecture(lec.id)
                                .observe(getViewLifecycleOwner(), res -> {
                                    if (res.status == Resource.Status.SUCCESS) {
                                        loadLectures();
                                    } else if (res.status == Resource.Status.ERROR) {
                                        Toast.makeText(requireContext(), res.message, Toast.LENGTH_SHORT).show();
                                    }
                                }))
                .show();
    }

    private void archiveLecture(@NonNull LectureModels.LectureDto lec) {
        LecturePulseApp.from(requireContext()).getLectureRepository()
                .archiveLecture(lec.id)
                .observe(getViewLifecycleOwner(), res -> {
                    if (res.status == Resource.Status.SUCCESS) loadLectures();
                    else if (res.status == Resource.Status.ERROR) Toast.makeText(requireContext(), res.message, Toast.LENGTH_SHORT).show();
                });
    }

    private void confirmDelete(@NonNull LectureModels.LectureDto lec) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Delete draft lecture?")
                .setMessage("This permanently removes \"" + lec.title + "\" and all attached data.")
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (d, w) ->
                        LecturePulseApp.from(requireContext()).getLectureRepository()
                                .deleteLecture(lec.id)
                                .observe(getViewLifecycleOwner(), res -> {
                                    if (res.status == Resource.Status.SUCCESS) loadLectures();
                                    else if (res.status == Resource.Status.ERROR) Toast.makeText(requireContext(), res.message, Toast.LENGTH_SHORT).show();
                                }))
                .show();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
