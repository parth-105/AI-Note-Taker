package com.lecturepulse.app.ui.shared;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.data.model.AiNoteModels;
import com.lecturepulse.app.databinding.FragmentNotesBinding;

import java.util.List;

public class NotesFragment extends Fragment {

    private static final String ARG_LECTURE_ID = "lecture_id";
    private static final String ARG_IS_FACULTY = "is_faculty";

    private FragmentNotesBinding binding;
    private NotesAdapter adapter;
    private String lectureId;
    private boolean isFaculty;

    public static NotesFragment newInstance(@NonNull String lectureId, boolean isFaculty) {
        NotesFragment f = new NotesFragment();
        Bundle args = new Bundle();
        args.putString(ARG_LECTURE_ID, lectureId);
        args.putBoolean(ARG_IS_FACULTY, isFaculty);
        f.setArguments(args);
        return f;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentNotesBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        lectureId = requireArguments().getString(ARG_LECTURE_ID, "");
        isFaculty = requireArguments().getBoolean(ARG_IS_FACULTY, false);

        binding.cardSynthesize.setVisibility(isFaculty ? View.VISIBLE : View.GONE);
        binding.btnSynthesize.setOnClickListener(v -> synthesize());

        adapter = new NotesAdapter();
        binding.rvNotes.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvNotes.setAdapter(adapter);
        binding.swipeRefresh.setOnRefreshListener(this::loadNotes);

        loadNotes();
    }

    private void loadNotes() {
        LecturePulseApp.from(requireContext()).getAiNoteRepository()
                .listNotes(lectureId)
                .observe(getViewLifecycleOwner(), res -> {
                    if (binding == null) return;
                    if (res.status == Resource.Status.LOADING) {
                        if (adapter.getItemCount() == 0) binding.skeleton.getRoot().setVisibility(View.VISIBLE);
                        return;
                    }
                    binding.skeleton.getRoot().setVisibility(View.GONE);
                    binding.swipeRefresh.setRefreshing(false);
                    if (res.status == Resource.Status.SUCCESS && res.data != null) {
                        List<AiNoteModels.SynthesizedNoteDto> items = res.data;
                        adapter.submitList(items);
                        if (items.isEmpty()) {
                            binding.emptyState.show(R.drawable.ic_illust_empty,
                                    "No collective notes yet",
                                    isFaculty ? "Tap Synthesize above to weave observations and slides into a study note."
                                            : "Collective notes appear once your faculty synthesizes the session.",
                                    null, null);
                        } else {
                            binding.emptyState.hide();
                        }
                    } else {
                        binding.emptyState.showError(res.message != null ? res.message : "Could not load notes",
                                v -> loadNotes());
                    }
                });
    }

    private void synthesize() {
        String focus = binding.etFocus.getText() != null ? binding.etFocus.getText().toString().trim() : "";
        binding.btnSynthesize.setEnabled(false);
        binding.weavingState.setVisibility(View.VISIBLE);
        LecturePulseApp app = LecturePulseApp.from(requireContext());
        app.getAiNoteRepository().synthesizeNote(lectureId, focus)
                .observe(getViewLifecycleOwner(), res -> {
                    if (res.status == Resource.Status.LOADING || binding == null) return;
                    binding.btnSynthesize.setEnabled(true);
                    binding.weavingState.setVisibility(View.GONE);
                    if (res.status == Resource.Status.SUCCESS) {
                        app.getFeedbackManager().playSuccess(binding.btnSynthesize);
                        binding.etFocus.setText("");
                        loadNotes();
                    } else {
                        Toast.makeText(requireContext(), res.message != null ? res.message : "Synthesis failed", Toast.LENGTH_LONG).show();
                    }
                });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
