package com.lecturepulse.app.ui.auth;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.core.Validators;
import com.lecturepulse.app.databinding.FragmentRegisterBinding;

public class RegisterFragment extends Fragment {

    private FragmentRegisterBinding binding;
    private String selectedRole = "STUDENT";

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentRegisterBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        binding.btnBack.setOnClickListener(v -> requireActivity().getOnBackPressedDispatcher().onBackPressed());
        binding.cardRoleStudent.setOnClickListener(v -> selectRole("STUDENT"));
        binding.cardRoleFaculty.setOnClickListener(v -> selectRole("FACULTY"));
        updateRoleCards();

        binding.btnRegister.setOnClickListener(v -> submit());
    }

    private void selectRole(@NonNull String role) {
        if (role.equals(selectedRole)) return;
        selectedRole = role;
        LecturePulseApp.from(requireContext()).getFeedbackManager().hapticTick(binding.getRoot());
        updateRoleCards();
    }

    private void updateRoleCards() {
        boolean isStudent = "STUDENT".equals(selectedRole);
        int primary = MaterialColors.getColor(binding.getRoot(), androidx.appcompat.R.attr.colorPrimary);
        int primaryContainer = MaterialColors.getColor(binding.getRoot(), com.google.android.material.R.attr.colorPrimaryContainer);
        int onPrimaryContainer = MaterialColors.getColor(binding.getRoot(), com.google.android.material.R.attr.colorOnPrimaryContainer);
        int outlineVariant = MaterialColors.getColor(binding.getRoot(), com.google.android.material.R.attr.colorOutlineVariant);
        int surfaceLow = MaterialColors.getColor(binding.getRoot(), com.google.android.material.R.attr.colorSurfaceContainer);
        int onSurfaceVariant = MaterialColors.getColor(binding.getRoot(), com.google.android.material.R.attr.colorOnSurfaceVariant);
        int surfaceCard = MaterialColors.getColor(binding.getRoot(), com.google.android.material.R.attr.colorSurfaceContainerLowest);
        float dp = getResources().getDisplayMetrics().density;

        binding.cardRoleStudent.setStrokeColor(isStudent ? primary : outlineVariant);
        binding.cardRoleStudent.setStrokeWidth(Math.round((isStudent ? 2f : 1f) * dp));
        binding.cardRoleStudent.setCardBackgroundColor(isStudent ? primaryContainer : surfaceCard);
        binding.ivRoleStudent.setBackgroundTintList(ColorStateList.valueOf(isStudent ? surfaceCard : surfaceLow));
        binding.ivRoleStudent.setImageTintList(ColorStateList.valueOf(isStudent ? primary : onSurfaceVariant));

        binding.cardRoleFaculty.setStrokeColor(!isStudent ? primary : outlineVariant);
        binding.cardRoleFaculty.setStrokeWidth(Math.round((!isStudent ? 2f : 1f) * dp));
        binding.cardRoleFaculty.setCardBackgroundColor(!isStudent ? primaryContainer : surfaceCard);
        binding.ivRoleFaculty.setBackgroundTintList(ColorStateList.valueOf(!isStudent ? surfaceCard : surfaceLow));
        binding.ivRoleFaculty.setImageTintList(ColorStateList.valueOf(!isStudent ? primary : onSurfaceVariant));

        binding.tvRoleDesc.setText(isStudent ? R.string.role_student_desc : R.string.role_faculty_desc);
        binding.tvRoleDesc.setTextColor(isStudent ? onPrimaryContainer : onPrimaryContainer);
    }

    private void submit() {
        binding.errorBanner.setVisibility(View.GONE);
        String name = binding.etName.getText() != null ? binding.etName.getText().toString().trim() : "";
        String email = binding.etEmail.getText() != null ? binding.etEmail.getText().toString().trim() : "";
        String password = binding.etPassword.getText() != null ? binding.etPassword.getText().toString() : "";

        binding.tilName.setError(null);
        binding.tilEmail.setError(null);
        binding.tilPassword.setError(null);

        if (!Validators.isValidName(name)) {
            binding.tilName.setError("Enter your full name");
            return;
        }
        if (!Validators.isValidEmail(email)) {
            binding.tilEmail.setError("Enter a valid email address");
            return;
        }
        if (!Validators.isValidPassword(password)) {
            binding.tilPassword.setError("Password must be 6–100 characters");
            return;
        }

        setLoading(true);
        LecturePulseApp app = LecturePulseApp.from(requireContext());
        app.getAuthRepository().register(name, email, password, selectedRole)
                .observe(getViewLifecycleOwner(), res -> {
                    if (res.status == Resource.Status.LOADING) return;
                    setLoading(false);
                    if (res.status == Resource.Status.SUCCESS && res.data != null && res.data.user != null) {
                        app.getFeedbackManager().playSuccess(binding.btnRegister);
                        if (getActivity() instanceof AuthActivity) {
                            ((AuthActivity) getActivity()).navigateToHome(res.data.user.role);
                        }
                    } else {
                        binding.tvError.setText(res.message != null ? res.message : "Registration failed");
                        binding.errorBanner.setVisibility(View.VISIBLE);
                    }
                });
    }

    private void setLoading(boolean loading) {
        binding.btnRegister.setEnabled(!loading);
        binding.progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.btnRegister.setText(loading ? "Creating account…" : getString(R.string.action_create_account));
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
