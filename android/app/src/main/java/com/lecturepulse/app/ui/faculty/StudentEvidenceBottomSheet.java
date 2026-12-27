package com.lecturepulse.app.ui.faculty;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.lecturepulse.app.databinding.SheetStudentEvidenceBinding;
import com.lecturepulse.app.ui.common.AvatarHelper;
import com.lecturepulse.app.ui.shared.LearningGapsFragment;

public class StudentEvidenceBottomSheet extends BottomSheetDialogFragment {

    private static final String ARG_LECTURE = "lecture_id";
    private static final String ARG_STUDENT = "student_id";
    private static final String ARG_NAME = "student_name";

    public static StudentEvidenceBottomSheet newInstance(@NonNull String lectureId,
                                                         @NonNull String studentId,
                                                         @NonNull String studentName) {
        StudentEvidenceBottomSheet s = new StudentEvidenceBottomSheet();
        Bundle args = new Bundle();
        args.putString(ARG_LECTURE, lectureId);
        args.putString(ARG_STUDENT, studentId);
        args.putString(ARG_NAME, studentName);
        s.setArguments(args);
        return s;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        SheetStudentEvidenceBinding b = SheetStudentEvidenceBinding.inflate(inflater, container, false);
        String name = requireArguments().getString(ARG_NAME, "Student");
        AvatarHelper.bind(b.tvSheetAvatar, name);
        b.tvSheetName.setText(name);
        b.btnCloseSheet.setOnClickListener(v -> dismiss());

        if (savedInstanceState == null) {
            getChildFragmentManager().beginTransaction()
                    .replace(b.sheetContent.getId(), LearningGapsFragment.newInstance(
                            requireArguments().getString(ARG_LECTURE, ""),
                            requireArguments().getString(ARG_STUDENT, "")))
                    .commit();
        }
        return b.getRoot();
    }
}
