package com.lecturepulse.app.ui.faculty;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.data.model.LectureModels;
import com.lecturepulse.app.databinding.DialogLectureFormBinding;

public class LectureFormBottomSheet extends BottomSheetDialogFragment {

    private DialogLectureFormBinding binding;
    private Runnable onSaved;
    @Nullable private String editLectureId;
    @Nullable private LectureModels.LectureDto initial;

    public static LectureFormBottomSheet forCreate(@NonNull Runnable onSaved) {
        LectureFormBottomSheet s = new LectureFormBottomSheet();
        s.onSaved = onSaved;
        return s;
    }

    public static LectureFormBottomSheet forEdit(@NonNull LectureModels.LectureDto lec,
                                                 @NonNull Runnable onSaved) {
        LectureFormBottomSheet s = new LectureFormBottomSheet();
        s.editLectureId = lec.id;
        s.initial = lec;
        s.onSaved = onSaved;
        return s;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = DialogLectureFormBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (editLectureId != null && initial != null) {
            binding.tvSheetTitle.setText("Edit Lecture");
            binding.btnSave.setText("Save Changes");
            binding.etTitle.setText(initial.title);
            binding.etSubject.setText(initial.subject);
            binding.etTopic.setText(initial.topic);
            binding.etDescription.setText(initial.description);
            binding.switchImages.setChecked(initial.allowsImages());
            binding.switchText.setChecked(initial.allowsText());
        }
        binding.btnSave.setOnClickListener(v -> submit());
    }

    private void submit() {
        String title = val(binding.etTitle.getText());
        if (title.isEmpty()) {
            binding.tilTitle.setError("Title is required");
            return;
        }
        binding.tilTitle.setError(null);
        String subject = val(binding.etSubject.getText());
        String topic = val(binding.etTopic.getText());
        String desc = val(binding.etDescription.getText());
        boolean allowImg = binding.switchImages.isChecked();
        boolean allowTxt = binding.switchText.isChecked();

        binding.btnSave.setEnabled(false);
        LecturePulseApp app = LecturePulseApp.from(requireContext());
        if (editLectureId == null) {
            app.getLectureRepository().createLecture(
                    new LectureModels.CreateLectureRequest(title, subject, topic, desc, allowImg, allowTxt))
                    .observe(getViewLifecycleOwner(), this::handleResult);
        } else {
            app.getLectureRepository().updateLecture(editLectureId,
                    new LectureModels.UpdateLectureRequest(title, subject, topic, desc, allowImg, allowTxt))
                    .observe(getViewLifecycleOwner(), this::handleResult);
        }
    }

    private void handleResult(Resource<LectureModels.LectureDto> res) {
        if (res.status == Resource.Status.LOADING || binding == null) return;
        binding.btnSave.setEnabled(true);
        if (res.status == Resource.Status.SUCCESS) {
            LecturePulseApp.from(requireContext()).getFeedbackManager().playSuccess(binding.btnSave);
            if (onSaved != null) onSaved.run();
            dismiss();
        } else {
            Toast.makeText(requireContext(), res.message != null ? res.message : "Save failed", Toast.LENGTH_SHORT).show();
        }
    }

    private static String val(@Nullable CharSequence cs) {
        return cs != null ? cs.toString().trim() : "";
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
