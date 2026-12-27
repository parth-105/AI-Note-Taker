package com.lecturepulse.app.ui.shared;

import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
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

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.data.model.MaterialModels;
import com.lecturepulse.app.databinding.FragmentMaterialsBinding;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.List;

public class MaterialsFragment extends Fragment {

    private static final String ARG_LECTURE_ID = "lecture_id";
    private static final String ARG_IS_FACULTY = "is_faculty";
    private static final long MAX_MATERIAL_BYTES = 20L * 1024L * 1024L;

    private FragmentMaterialsBinding binding;
    private MaterialAdapter adapter;
    private String lectureId;
    private boolean isFaculty;

    private final ActivityResultLauncher<String[]> pickDocLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::handlePickedUri);

    public static MaterialsFragment newInstance(@NonNull String lectureId, boolean isFaculty) {
        MaterialsFragment f = new MaterialsFragment();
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
        binding = FragmentMaterialsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        lectureId = requireArguments().getString(ARG_LECTURE_ID, "");
        isFaculty = requireArguments().getBoolean(ARG_IS_FACULTY, false);

        binding.uploadBar.setVisibility(isFaculty ? View.VISIBLE : View.GONE);
        binding.btnUpload.setOnClickListener(v -> pickDocLauncher.launch(new String[]{
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                "application/vnd.ms-powerpoint"
        }));

        adapter = new MaterialAdapter(isFaculty, new MaterialAdapter.Listener() {
            @Override
            public void onDownload(@NonNull MaterialModels.LectureMaterialDto item) {
                downloadAndOpen(item);
            }

            @Override
            public void onDelete(@NonNull MaterialModels.LectureMaterialDto item) {
                confirmDelete(item);
            }
        });

        binding.rvMaterials.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvMaterials.setAdapter(adapter);
        binding.swipeRefresh.setOnRefreshListener(this::loadMaterials);

        loadMaterials();
    }

    private void loadMaterials() {
        LecturePulseApp.from(requireContext()).getMaterialRepository()
                .listMaterials(lectureId)
                .observe(getViewLifecycleOwner(), res -> {
                    if (binding == null) return;
                    if (res.status == Resource.Status.LOADING) {
                        if (adapter.getItemCount() == 0) binding.skeleton.getRoot().setVisibility(View.VISIBLE);
                        return;
                    }
                    binding.skeleton.getRoot().setVisibility(View.GONE);
                    binding.swipeRefresh.setRefreshing(false);
                    if (res.status == Resource.Status.SUCCESS && res.data != null) {
                        List<MaterialModels.LectureMaterialDto> items = res.data;
                        adapter.submitList(items);
                        if (items.isEmpty()) {
                            binding.emptyState.show(R.drawable.ic_illust_empty,
                                    "No slides uploaded",
                                    isFaculty ? "Upload PDF or PPTX slides to power grounded AI answers."
                                            : "Your faculty hasn't uploaded lecture slides yet.",
                                    null, null);
                        } else {
                            binding.emptyState.hide();
                        }
                    } else {
                        binding.emptyState.showError(res.message != null ? res.message : "Failed to load materials",
                                v -> loadMaterials());
                    }
                });
    }

    private void handlePickedUri(@Nullable Uri uri) {
        if (uri == null || binding == null) return;
        String displayName = queryDisplayName(uri);
        String lower = displayName.toLowerCase();
        String mime;
        if (lower.endsWith(".pdf")) {
            mime = "application/pdf";
        } else if (lower.endsWith(".pptx")) {
            mime = "application/vnd.openxmlformats-officedocument.presentationml.presentation";
        } else {
            Toast.makeText(requireContext(), "Please choose a .pdf or .pptx file", Toast.LENGTH_SHORT).show();
            return;
        }

        File cached = copyUriToCache(uri, displayName);
        if (cached == null) {
            Toast.makeText(requireContext(), "Could not read selected file", Toast.LENGTH_SHORT).show();
            return;
        }
        if (cached.length() > MAX_MATERIAL_BYTES) {
            Toast.makeText(requireContext(), "File exceeds 20 MB limit", Toast.LENGTH_SHORT).show();
            return;
        }

        binding.btnUpload.setEnabled(false);
        binding.uploadProgress.setVisibility(View.VISIBLE);
        LecturePulseApp app = LecturePulseApp.from(requireContext());
        app.getMaterialRepository().uploadMaterial(lectureId, cached, displayName, mime)
                .observe(getViewLifecycleOwner(), res -> {
                    if (res.status == Resource.Status.LOADING || binding == null) return;
                    binding.btnUpload.setEnabled(true);
                    binding.uploadProgress.setVisibility(View.GONE);
                    if (res.status == Resource.Status.SUCCESS) {
                        app.getFeedbackManager().playSuccess(binding.btnUpload);
                        Toast.makeText(requireContext(), "Slides uploaded", Toast.LENGTH_SHORT).show();
                        loadMaterials();
                    } else {
                        Toast.makeText(requireContext(), res.message != null ? res.message : "Upload failed", Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void downloadAndOpen(@NonNull MaterialModels.LectureMaterialDto item) {
        Toast.makeText(requireContext(), "Downloading " + item.getDisplayName() + "…", Toast.LENGTH_SHORT).show();
        LecturePulseApp.from(requireContext()).getMaterialRepository()
                .downloadMaterialToCache(requireContext(), lectureId, item)
                .observe(getViewLifecycleOwner(), res -> {
                    if (res.status == Resource.Status.LOADING || !isAdded()) return;
                    if (res.status == Resource.Status.SUCCESS && res.data != null) {
                        try {
                            Uri contentUri = FileProvider.getUriForFile(
                                    requireContext(),
                                    requireContext().getPackageName() + ".fileprovider",
                                    res.data);
                            Intent viewIntent = new Intent(Intent.ACTION_VIEW);
                            String mime = "pdf".equalsIgnoreCase(item.format)
                                    ? "application/pdf"
                                    : "application/vnd.openxmlformats-officedocument.presentationml.presentation";
                            viewIntent.setDataAndType(contentUri, mime);
                            viewIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            startActivity(Intent.createChooser(viewIntent, "Open slides"));
                        } catch (Exception e) {
                            Toast.makeText(requireContext(), "Saved to cache; install a PDF/PPTX viewer to open", Toast.LENGTH_LONG).show();
                        }
                    } else {
                        Toast.makeText(requireContext(), res.message != null ? res.message : "Download failed", Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void confirmDelete(@NonNull MaterialModels.LectureMaterialDto item) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Delete material?")
                .setMessage("Remove \"" + item.getDisplayName() + "\" from this lecture?")
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (d, w) ->
                        LecturePulseApp.from(requireContext()).getMaterialRepository()
                                .deleteMaterial(lectureId, item.id)
                                .observe(getViewLifecycleOwner(), res -> {
                                    if (res.status == Resource.Status.SUCCESS) {
                                        loadMaterials();
                                    } else if (res.status == Resource.Status.ERROR) {
                                        Toast.makeText(requireContext(), res.message, Toast.LENGTH_SHORT).show();
                                    }
                                }))
                .show();
    }

    private String queryDisplayName(@NonNull Uri uri) {
        String name = "slides.pdf";
        try (Cursor c = requireContext().getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = c.getString(idx);
            }
        } catch (Exception ignored) {
            // fallback name
        }
        return name;
    }

    @Nullable
    private File copyUriToCache(@NonNull Uri uri, @NonNull String name) {
        try {
            File dir = new File(requireContext().getCacheDir(), "materials");
            if (!dir.exists() && !dir.mkdirs()) return null;
            String safe = name.replaceAll("[^a-zA-Z0-9._-]", "_");
            File out = new File(dir, "up_" + safe);
            try (InputStream in = requireContext().getContentResolver().openInputStream(uri);
                 FileOutputStream fos = new FileOutputStream(out)) {
                if (in == null) return null;
                byte[] buf = new byte[8192];
                int r;
                while ((r = in.read(buf)) != -1) fos.write(buf, 0, r);
                fos.flush();
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
