package com.lecturepulse.app.ui.faculty;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.core.TimeFormatter;
import com.lecturepulse.app.data.model.LectureModels;
import com.lecturepulse.app.data.socket.SocketManager;
import com.lecturepulse.app.databinding.FragmentFacultyParticipantsBinding;
import com.lecturepulse.app.databinding.ItemParticipantCardBinding;
import com.lecturepulse.app.ui.common.AvatarHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class FacultyParticipantsFragment extends Fragment implements SocketManager.LectureEventListener {

    private static final String ARG_LECTURE_ID = "lecture_id";
    private FragmentFacultyParticipantsBinding binding;
    private String lectureId;
    private final List<LectureModels.ParticipantDto> fullRoster = new ArrayList<>();
    private final List<LectureModels.ParticipantDto> visibleRoster = new ArrayList<>();
    private RosterAdapter adapter;
    private String query = "";

    public static FacultyParticipantsFragment newInstance(@NonNull String lectureId) {
        FacultyParticipantsFragment f = new FacultyParticipantsFragment();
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
        binding = FragmentFacultyParticipantsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        lectureId = requireArguments().getString(ARG_LECTURE_ID, "");

        adapter = new RosterAdapter();
        binding.rvParticipants.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvParticipants.setAdapter(adapter);
        binding.swipeRefresh.setOnRefreshListener(this::loadRoster);

        binding.etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                query = s != null ? s.toString().trim().toLowerCase(Locale.US) : "";
                applyFilter();
            }
        });

        LecturePulseApp.from(requireContext()).getSocketManager().addListener(this);
        loadRoster();
    }

    private void loadRoster() {
        LecturePulseApp.from(requireContext()).getLectureRepository()
                .listParticipants(lectureId)
                .observe(getViewLifecycleOwner(), res -> {
                    if (binding == null) return;
                    if (res.status == Resource.Status.LOADING) {
                        if (fullRoster.isEmpty()) binding.skeleton.getRoot().setVisibility(View.VISIBLE);
                        return;
                    }
                    binding.skeleton.getRoot().setVisibility(View.GONE);
                    binding.swipeRefresh.setRefreshing(false);
                    if (res.status == Resource.Status.SUCCESS && res.data != null) {
                        fullRoster.clear();
                        fullRoster.addAll(res.data);
                        binding.tvRosterCount.setText(fullRoster.size() + (fullRoster.size() == 1 ? " student" : " students"));
                        applyFilter();
                    } else {
                        binding.emptyState.showError(res.message != null ? res.message : "Could not load roster",
                                v -> loadRoster());
                    }
                });
    }

    private void applyFilter() {
        if (binding == null) return;
        visibleRoster.clear();
        for (LectureModels.ParticipantDto p : fullRoster) {
            if (query.isEmpty()) {
                visibleRoster.add(p);
            } else {
                String n = p.student != null && p.student.name != null ? p.student.name.toLowerCase(Locale.US) : "";
                String e = p.student != null && p.student.email != null ? p.student.email.toLowerCase(Locale.US) : "";
                if (n.contains(query) || e.contains(query)) {
                    visibleRoster.add(p);
                }
            }
        }
        adapter.notifyDataSetChanged();
        if (visibleRoster.isEmpty()) {
            binding.emptyState.show(R.drawable.ic_illust_empty,
                    fullRoster.isEmpty() ? "No students joined yet" : "No matching students",
                    fullRoster.isEmpty()
                            ? "Project the QR code so students can join live."
                            : "Try searching with a different name or email.",
                    null, null);
        } else {
            binding.emptyState.hide();
        }
    }

    @Override
    public void onStudentJoined(@NonNull String id, @NonNull String studentId, @Nullable Boolean isNew) {
        if (lectureId.equals(id) && binding != null) {
            loadRoster();
        }
    }

    @Override
    public void onDestroyView() {
        LecturePulseApp.from(requireContext()).getSocketManager().removeListener(this);
        super.onDestroyView();
        binding = null;
    }

    private class RosterAdapter extends RecyclerView.Adapter<RosterAdapter.VH> {
        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(ItemParticipantCardBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            LectureModels.ParticipantDto p = visibleRoster.get(position);
            String name = p.student != null && p.student.name != null ? p.student.name : "Student";
            String email = p.student != null && p.student.email != null ? p.student.email : "—";
            AvatarHelper.bind(h.b.tvAvatar, name);
            h.b.tvName.setText(name);
            h.b.tvEmail.setText(email);
            h.b.tvTimes.setText("Joined " + TimeFormatter.formatClockTime(p.joinedAt)
                    + " • Active " + TimeFormatter.formatRelativeTime(p.lastActiveAt));
            h.b.getRoot().setOnClickListener(v -> {
                if (p.student != null && p.student.id != null) {
                    StudentEvidenceBottomSheet.newInstance(lectureId, p.student.id, name)
                            .show(getChildFragmentManager(), "student_evidence");
                }
            });
        }

        @Override
        public int getItemCount() {
            return visibleRoster.size();
        }

        class VH extends RecyclerView.ViewHolder {
            final ItemParticipantCardBinding b;
            VH(ItemParticipantCardBinding b) {
                super(b.getRoot());
                this.b = b;
            }
        }
    }
}
