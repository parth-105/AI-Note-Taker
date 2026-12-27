package com.lecturepulse.app.ui.student;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.journeyapps.barcodescanner.ScanContract;
import com.journeyapps.barcodescanner.ScanOptions;
import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.core.SessionCodeFormatter;
import com.lecturepulse.app.data.model.LectureModels;
import com.lecturepulse.app.databinding.FragmentStudentHomeBinding;
import com.lecturepulse.app.ui.common.AvatarHelper;
import com.lecturepulse.app.ui.shared.LectureCardAdapter;

import java.util.List;

public class StudentHomeFragment extends Fragment {

    private FragmentStudentHomeBinding binding;
    private LectureCardAdapter adapter;

    private final ActivityResultLauncher<ScanOptions> qrLauncher =
            registerForActivityResult(new ScanContract(), result -> {
                if (!isAdded() || binding == null || result.getContents() == null) return;
                String raw = result.getContents().trim();
                // Security: strictly extract/validate a 4-char CLI code; never open arbitrary URLs
                String normalized = SessionCodeFormatter.normalizeForSubmit(raw);
                if (!SessionCodeFormatter.isValidCode(normalized)) {
                    binding.tvJoinError.setText(R.string.qr_invalid_code);
                    binding.tvJoinError.setVisibility(View.VISIBLE);
                    return;
                }
                binding.etCode.setText(normalized.replace("CLI-", ""));
                joinByCode();
            });

    private final ActivityResultLauncher<String> cameraPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (!isAdded()) return;
                if (Boolean.TRUE.equals(granted)) {
                    launchQrScanner();
                } else {
                    Toast.makeText(requireContext(), R.string.camera_permission_needed, Toast.LENGTH_LONG).show();
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentStudentHomeBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        LecturePulseApp app = LecturePulseApp.from(requireContext());
        String name = app.getSessionStore().getUserName();
        if (name != null && !name.trim().isEmpty()) {
            binding.tvGreeting.setText("Hi, " + name.trim().split("\\s+")[0]);
        }
        AvatarHelper.bind(binding.tvAvatar, name);

        adapter = new LectureCardAdapter(false, this::openLecture);
        binding.rvLectures.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvLectures.setAdapter(adapter);

        binding.swipeRefresh.setOnRefreshListener(this::loadLectures);
        binding.btnJoin.setOnClickListener(v -> joinByCode());
        binding.btnScanQr.setOnClickListener(v -> requestAndScanQr());

        loadLectures();
    }

    private void requestAndScanQr() {
        LecturePulseApp.from(requireContext()).getFeedbackManager().hapticTick(binding.btnScanQr);
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            launchQrScanner();
        } else {
            cameraPermLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    private void launchQrScanner() {
        ScanOptions options = new ScanOptions();
        options.setPrompt("Point at the projector QR code");
        options.setBeepEnabled(false);
        options.setOrientationLocked(false);
        options.setDesiredBarcodeFormats(ScanOptions.QR_CODE);
        qrLauncher.launch(options);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (binding != null) loadLectures();
    }

    private void loadLectures() {
        LecturePulseApp.from(requireContext()).getLectureRepository()
                .listLectures(null)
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
                        int liveCount = 0;
                        for (LectureModels.LectureDto lec : items) {
                            if (lec.isActive()) liveCount++;
                        }
                        if (items.isEmpty()) {
                            binding.tvLectureCount.setVisibility(View.GONE);
                            binding.emptyState.show(R.drawable.ic_illust_empty,
                                    "No lectures joined yet",
                                    "Enter a CLI-XXXX session code or scan a QR code above to join your first live lecture.",
                                    null, null);
                        } else {
                            binding.tvLectureCount.setVisibility(View.VISIBLE);
                            binding.tvLectureCount.setText(liveCount > 0
                                    ? liveCount + " live • " + items.size() + " total"
                                    : items.size() + " sessions");
                            binding.emptyState.hide();
                        }
                    } else {
                        binding.emptyState.showError(res.message != null ? res.message : "Could not load lectures",
                                v -> loadLectures());
                    }
                });
    }

    private void joinByCode() {
        binding.tvJoinError.setVisibility(View.GONE);
        String raw = binding.etCode.getText() != null ? binding.etCode.getText().toString() : "";
        String normalized = SessionCodeFormatter.normalizeForSubmit(raw);
        if (!SessionCodeFormatter.isValidCode(normalized)) {
            binding.tvJoinError.setText("Enter a valid 4-character code (e.g. A7K2).");
            binding.tvJoinError.setVisibility(View.VISIBLE);
            return;
        }

        binding.btnJoin.setEnabled(false);
        LecturePulseApp app = LecturePulseApp.from(requireContext());
        // Always HTTP POST /api/lectures/join BEFORE Socket lecture:join to avoid server race
        app.getLectureRepository().joinLecture(normalized)
                .observe(getViewLifecycleOwner(), res -> {
                    if (res.status == Resource.Status.LOADING || binding == null) return;
                    binding.btnJoin.setEnabled(true);
                    if (res.status == Resource.Status.SUCCESS && res.data != null && res.data.lecture != null) {
                        app.getFeedbackManager().playJoin(binding.btnJoin);
                        binding.etCode.setText("");
                        openLecture(res.data.lecture);
                    } else {
                        binding.tvJoinError.setText(res.message != null ? res.message : "Could not join lecture");
                        binding.tvJoinError.setVisibility(View.VISIBLE);
                    }
                });
    }

    private void openLecture(@NonNull LectureModels.LectureDto lec) {
        if (lec.id == null) return;
        startActivity(StudentLectureActivity.createIntent(requireContext(), lec.id, lec.title, lec.topic, lec.status));
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
