package com.lecturepulse.app.ui.student;

import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.data.model.LectureModels;
import com.lecturepulse.app.data.model.ObservationModels;
import com.lecturepulse.app.data.socket.SocketManager;
import com.lecturepulse.app.databinding.FragmentStudentFeedBinding;
import com.lecturepulse.app.ui.shared.ObservationAdapter;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class StudentFeedFragment extends Fragment implements SocketManager.LectureEventListener {

    private static final String ARG_LECTURE_ID = "lecture_id";
    private static final long MAX_IMAGE_BYTES = 8L * 1024L * 1024L;

    private FragmentStudentFeedBinding binding;
    private ObservationAdapter adapter;
    private final List<ObservationModels.ObservationDto> items = new ArrayList<>();
    private String lectureId;
    private String selectedType = "CONFUSION";
    private boolean allowText = true;
    private boolean allowImages = true;
    private boolean isActive = true;
    private File pendingCameraFile;

    private final ActivityResultLauncher<Uri> cameraLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), success -> {
                if (Boolean.TRUE.equals(success) && pendingCameraFile != null && pendingCameraFile.exists()) {
                    uploadImageFile(pendingCameraFile, "image/jpeg");
                }
            });

    private final ActivityResultLauncher<String> galleryLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri == null || !isAdded()) return;
                String mime = requireContext().getContentResolver().getType(uri);
                if (mime == null || !isSupportedImageMime(mime)) {
                    Toast.makeText(requireContext(), "Choose a JPEG, PNG, WebP, or GIF image", Toast.LENGTH_SHORT).show();
                    return;
                }
                File copied = copyImageToCache(uri, mime);
                if (copied != null) uploadImageFile(copied, mime);
            });

    public static StudentFeedFragment newInstance(@NonNull String lectureId) {
        StudentFeedFragment f = new StudentFeedFragment();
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
        binding = FragmentStudentFeedBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        lectureId = requireArguments().getString(ARG_LECTURE_ID, "");

        adapter = new ObservationAdapter();
        LinearLayoutManager lm = new LinearLayoutManager(requireContext());
        lm.setStackFromEnd(true);
        binding.rvFeed.setLayoutManager(lm);
        binding.rvFeed.setAdapter(adapter);
        binding.swipeRefresh.setOnRefreshListener(this::loadFeed);

        binding.chipGroupType.setOnCheckedStateChangeListener((group, ids) -> {
            if (ids.isEmpty()) return;
            LecturePulseApp.from(requireContext()).getFeedbackManager().hapticTick(group);
            int id = ids.get(0);
            if (id == R.id.chipConfusion) selectedType = "CONFUSION";
            else if (id == R.id.chipQuestion) selectedType = "QUESTION";
            else if (id == R.id.chipImportant) selectedType = "IMPORTANT";
            else if (id == R.id.chipExample) selectedType = "EXAMPLE";
            else selectedType = "NOTE";
        });

        binding.btnSend.setOnClickListener(v -> sendText());
        binding.btnCamera.setOnClickListener(v -> launchCamera());
        binding.btnGallery.setOnClickListener(v -> galleryLauncher.launch("image/*"));

        LecturePulseApp.from(requireContext()).getSocketManager().addListener(this);
        loadFeed();
    }

    public void applyLectureOptions(@NonNull LectureModels.LectureDto lecture) {
        this.isActive = lecture.isActive();
        this.allowText = lecture.allowsText();
        this.allowImages = lecture.allowsImages();
        if (binding == null) return;

        boolean canText = isActive && allowText;
        boolean canImg = isActive && allowImages;
        binding.etObservation.setEnabled(canText);
        binding.btnSend.setEnabled(canText);
        binding.btnCamera.setEnabled(canImg);
        binding.btnGallery.setEnabled(canImg);

        if (!isActive) {
            binding.tvOptionHint.setText("Lecture is not active — posting is disabled.");
            binding.tvOptionHint.setVisibility(View.VISIBLE);
        } else if (!allowImages && !allowText) {
            binding.tvOptionHint.setText("Posting is disabled by faculty for this lecture.");
            binding.tvOptionHint.setVisibility(View.VISIBLE);
        } else if (!allowImages) {
            binding.tvOptionHint.setText("Image uploads are disabled by faculty.");
            binding.tvOptionHint.setVisibility(View.VISIBLE);
        } else if (!allowText) {
            binding.tvOptionHint.setText("Text observations are disabled — photo capture only.");
            binding.tvOptionHint.setVisibility(View.VISIBLE);
        } else {
            binding.tvOptionHint.setVisibility(View.GONE);
        }
    }

    private void loadFeed() {
        LecturePulseApp.from(requireContext()).getObservationRepository()
                .listObservations(lectureId, null, null, null)
                .observe(getViewLifecycleOwner(), res -> {
                    if (binding == null) return;
                    if (res.status == Resource.Status.LOADING) {
                        if (items.isEmpty()) binding.skeleton.getRoot().setVisibility(View.VISIBLE);
                        return;
                    }
                    binding.skeleton.getRoot().setVisibility(View.GONE);
                    binding.swipeRefresh.setRefreshing(false);
                    if (res.status == Resource.Status.SUCCESS && res.data != null) {
                        items.clear();
                        items.addAll(res.data);
                        adapter.submitList(new ArrayList<>(items));
                        if (!items.isEmpty()) binding.rvFeed.scrollToPosition(items.size() - 1);
                        toggleEmpty();
                    } else {
                        binding.emptyState.showError(res.message != null ? res.message : "Could not load feed",
                                v -> loadFeed());
                    }
                });
    }

    private void sendText() {
        String text = binding.etObservation.getText() != null ? binding.etObservation.getText().toString().trim() : "";
        if (text.isEmpty()) {
            Toast.makeText(requireContext(), "Write a brief signal before sending", Toast.LENGTH_SHORT).show();
            return;
        }
        int elapsed = (getActivity() instanceof StudentLectureActivity)
                ? ((StudentLectureActivity) getActivity()).currentElapsedSec() : 0;
        String key = UUID.randomUUID().toString();

        binding.btnSend.setEnabled(false);
        binding.sendProgress.setVisibility(View.VISIBLE);
        LecturePulseApp app = LecturePulseApp.from(requireContext());
        app.getObservationRepository().submitTextObservation(lectureId, selectedType, text, elapsed, key)
                .observe(getViewLifecycleOwner(), res -> {
                    if (res.status == Resource.Status.LOADING || binding == null) return;
                    binding.btnSend.setEnabled(isActive && allowText);
                    binding.sendProgress.setVisibility(View.GONE);
                    if (res.status == Resource.Status.SUCCESS && res.data != null) {
                        app.getFeedbackManager().playSend(binding.btnSend);
                        binding.etObservation.setText("");
                        if (res.data.observation != null) appendUnique(res.data.observation);
                    } else {
                        Toast.makeText(requireContext(), res.message != null ? res.message : "Send failed", Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void launchCamera() {
        try {
            File dir = new File(requireContext().getCacheDir(), "camera");
            if (!dir.exists() && !dir.mkdirs()) return;
            pendingCameraFile = new File(dir, "obs_" + System.currentTimeMillis() + ".jpg");
            Uri uri = FileProvider.getUriForFile(requireContext(),
                    requireContext().getPackageName() + ".fileprovider", pendingCameraFile);
            cameraLauncher.launch(uri);
        } catch (Exception e) {
            Toast.makeText(requireContext(), "Camera unavailable on this device", Toast.LENGTH_SHORT).show();
        }
    }

    private void uploadImageFile(@NonNull File file, @NonNull String mimeType) {
        if (file.length() > MAX_IMAGE_BYTES) {
            Toast.makeText(requireContext(), "Image exceeds 8 MB limit", Toast.LENGTH_SHORT).show();
            return;
        }
        String caption = binding.etObservation.getText() != null ? binding.etObservation.getText().toString().trim() : "";
        int elapsed = (getActivity() instanceof StudentLectureActivity)
                ? ((StudentLectureActivity) getActivity()).currentElapsedSec() : 0;
        String key = UUID.randomUUID().toString();

        binding.sendProgress.setVisibility(View.VISIBLE);
        binding.btnCamera.setEnabled(false);
        binding.btnGallery.setEnabled(false);
        LecturePulseApp app = LecturePulseApp.from(requireContext());
        app.getObservationRepository().submitImageObservation(lectureId, selectedType, caption, elapsed, key, file, mimeType)
                .observe(getViewLifecycleOwner(), res -> {
                    if (res.status == Resource.Status.LOADING || binding == null) return;
                    binding.sendProgress.setVisibility(View.GONE);
                    binding.btnCamera.setEnabled(isActive && allowImages);
                    binding.btnGallery.setEnabled(isActive && allowImages);
                    if (res.status == Resource.Status.SUCCESS && res.data != null) {
                        app.getFeedbackManager().playSuccess(binding.btnCamera);
                        binding.etObservation.setText("");
                        if (res.data.observation != null) {
                            appendUnique(res.data.observation);
                            if (res.data.observation.hasOcrText()) {
                                Toast.makeText(requireContext(), "OCR extracted text from image", Toast.LENGTH_SHORT).show();
                            }
                        }
                    } else {
                        Toast.makeText(requireContext(), res.message != null ? res.message : "Image upload failed", Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void appendUnique(@NonNull ObservationModels.ObservationDto obs) {
        String id = obs.getResolvedId();
        for (ObservationModels.ObservationDto existing : items) {
            if (!id.isEmpty() && id.equals(existing.getResolvedId())) return;
        }
        items.add(obs);
        adapter.submitList(new ArrayList<>(items), () -> {
            if (binding != null && !items.isEmpty()) {
                binding.rvFeed.smoothScrollToPosition(items.size() - 1);
            }
        });
        toggleEmpty();
    }

    private void toggleEmpty() {
        if (binding == null) return;
        if (items.isEmpty()) {
            binding.emptyState.show(R.drawable.ic_illust_empty,
                    "Quiet classroom so far",
                    "Capture a quick confusion signal, question, or slide photo below.",
                    null, null);
        } else {
            binding.emptyState.hide();
        }
    }

    @Override
    public void onObservationNew(@NonNull ObservationModels.ObservationDto observation) {
        if (lectureId.equals(observation.lectureId) && binding != null) {
            appendUnique(observation);
        }
    }

    private static boolean isSupportedImageMime(@NonNull String mime) {
        return "image/jpeg".equals(mime) || "image/png".equals(mime)
                || "image/webp".equals(mime) || "image/gif".equals(mime);
    }

    @Nullable
    private File copyImageToCache(@NonNull Uri uri, @NonNull String mime) {
        String ext = mime.contains("png") ? ".png" : mime.contains("webp") ? ".webp" : mime.contains("gif") ? ".gif" : ".jpg";
        try {
            File dir = new File(requireContext().getCacheDir(), "camera");
            if (!dir.exists() && !dir.mkdirs()) return null;
            File out = new File(dir, "gal_" + System.currentTimeMillis() + ext);
            try (InputStream in = requireContext().getContentResolver().openInputStream(uri);
                 FileOutputStream fos = new FileOutputStream(out)) {
                if (in == null) return null;
                byte[] buf = new byte[8192];
                int r;
                while ((r = in.read(buf)) != -1) fos.write(buf, 0, r);
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public void onDestroyView() {
        LecturePulseApp.from(requireContext()).getSocketManager().removeListener(this);
        super.onDestroyView();
        binding = null;
    }
}
