package com.lecturepulse.app.ui.faculty;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.lecturepulse.app.R;
import com.lecturepulse.app.databinding.FragmentFacultyNotesAiBinding;
import com.lecturepulse.app.ui.shared.AiAssistantFragment;
import com.lecturepulse.app.ui.shared.NotesFragment;

public class FacultyNotesAiFragment extends Fragment {

    private static final String ARG_LECTURE_ID = "lecture_id";
    private FragmentFacultyNotesAiBinding binding;
    private String lectureId;

    public static FacultyNotesAiFragment newInstance(@NonNull String lectureId) {
        FacultyNotesAiFragment f = new FacultyNotesAiFragment();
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
        binding = FragmentFacultyNotesAiBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        lectureId = requireArguments().getString(ARG_LECTURE_ID, "");

        binding.toggleSubTab.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            if (id == R.id.btnTabAi) {
                swap(AiAssistantFragment.newInstance(lectureId));
            } else {
                swap(NotesFragment.newInstance(lectureId, true));
            }
        });

        if (savedInstanceState == null) {
            swap(NotesFragment.newInstance(lectureId, true));
        }
    }

    private void swap(@NonNull Fragment child) {
        getChildFragmentManager().beginTransaction()
                .replace(R.id.subContainer, child)
                .commit();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
