package com.lecturepulse.app.ui.auth;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.lecturepulse.app.BuildConfig;
import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.core.Validators;
import com.lecturepulse.app.databinding.FragmentLoginBinding;
import com.lecturepulse.app.ui.settings.ServerUrlDialog;

public class LoginFragment extends Fragment {

    private FragmentLoginBinding binding;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentLoginBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (BuildConfig.ALLOW_SERVER_OVERRIDE) {
            binding.btnServerSettings.setVisibility(View.VISIBLE);
            binding.btnServerSettings.setText("Server: " + LecturePulseApp.from(requireContext()).getPreferences().getServerOrigin());
            binding.btnServerSettings.setOnClickListener(v ->
                    ServerUrlDialog.show(requireContext(), updated ->
                            binding.btnServerSettings.setText("Server: " + updated)));
        }

        binding.btnGoRegister.setOnClickListener(v -> {
            if (getActivity() instanceof AuthActivity) {
                ((AuthActivity) getActivity()).showFragment(new RegisterFragment(), true);
            }
        });

        binding.btnSignIn.setOnClickListener(v -> submit());
    }

    private void submit() {
        binding.errorBanner.setVisibility(View.GONE);
        String email = binding.etEmail.getText() != null ? binding.etEmail.getText().toString().trim() : "";
        String password = binding.etPassword.getText() != null ? binding.etPassword.getText().toString() : "";

        binding.tilEmail.setError(null);
        binding.tilPassword.setError(null);

        if (!Validators.isValidEmail(email)) {
            binding.tilEmail.setError("Enter a valid email address");
            return;
        }
        if (password.isEmpty()) {
            binding.tilPassword.setError("Enter your password");
            return;
        }

        setLoading(true);
        LecturePulseApp app = LecturePulseApp.from(requireContext());
        app.getAuthRepository().login(email, password).observe(getViewLifecycleOwner(), res -> {
            if (res.status == Resource.Status.LOADING) return;
            setLoading(false);
            if (res.status == Resource.Status.SUCCESS && res.data != null && res.data.user != null) {
                app.getFeedbackManager().playJoin(binding.btnSignIn);
                if (getActivity() instanceof AuthActivity) {
                    ((AuthActivity) getActivity()).navigateToHome(res.data.user.role);
                }
            } else {
                binding.tvError.setText(res.message != null ? res.message : "Sign in failed");
                binding.errorBanner.setVisibility(View.VISIBLE);
            }
        });
    }

    private void setLoading(boolean loading) {
        binding.btnSignIn.setEnabled(!loading);
        binding.btnGoRegister.setEnabled(!loading);
        binding.progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.btnSignIn.setText(loading ? "Signing in…" : "Sign in");
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
