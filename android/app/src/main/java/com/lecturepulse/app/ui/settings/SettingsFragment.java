package com.lecturepulse.app.ui.settings;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.fragment.app.Fragment;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.lecturepulse.app.BuildConfig;
import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.AppPreferences;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.data.model.HealthModels;
import com.lecturepulse.app.databinding.FragmentSettingsBinding;
import com.lecturepulse.app.ui.auth.AuthActivity;
import com.lecturepulse.app.ui.common.AvatarHelper;

public class SettingsFragment extends Fragment {

    private FragmentSettingsBinding binding;
    @Nullable
    private String currentDoclingUrl;
    private boolean doclingInitialLoaded;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentSettingsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        LecturePulseApp app = LecturePulseApp.from(requireContext());
        AppPreferences prefs = app.getPreferences();

        String name = app.getSessionStore().getUserName();
        AvatarHelper.bind(binding.tvProfileAvatar, name);
        binding.tvProfileName.setText(orDash(name));
        binding.tvProfileEmail.setText(orDash(app.getSessionStore().getUserEmail()));
        String role = app.getSessionStore().getUserRole();
        binding.tvProfileRole.setText(orDash(role));
        bindDoclingCard(app, role);

        // Refresh profile silently from /api/auth/me
        app.getAuthRepository().fetchMe().observe(getViewLifecycleOwner(), res -> {
            if (res.status == Resource.Status.SUCCESS && res.data != null && binding != null) {
                AvatarHelper.bind(binding.tvProfileAvatar, res.data.name);
                binding.tvProfileName.setText(orDash(res.data.name));
                binding.tvProfileEmail.setText(orDash(res.data.email));
                binding.tvProfileRole.setText(orDash(res.data.role));
                bindDoclingCard(app, res.data.role);
            }
        });

        int currentTheme = prefs.getThemeMode();
        renderThemeCards(currentTheme);

        binding.cardThemeSystem.setOnClickListener(v -> applyTheme(prefs, app, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM));
        binding.cardThemeLight.setOnClickListener(v -> applyTheme(prefs, app, AppCompatDelegate.MODE_NIGHT_NO));
        binding.cardThemeDark.setOnClickListener(v -> applyTheme(prefs, app, AppCompatDelegate.MODE_NIGHT_YES));

        binding.switchSound.setChecked(prefs.isSoundEnabled());
        binding.switchSound.setOnCheckedChangeListener((btn, checked) -> prefs.setSoundEnabled(checked));

        binding.switchHaptics.setChecked(prefs.isHapticsEnabled());
        binding.switchHaptics.setOnCheckedChangeListener((btn, checked) -> prefs.setHapticsEnabled(checked));

        if (BuildConfig.ALLOW_SERVER_OVERRIDE) {
            binding.cardServer.setVisibility(View.VISIBLE);
            binding.tvServerUrl.setText(prefs.getServerOrigin());
            binding.btnChangeUrl.setOnClickListener(v ->
                    ServerUrlDialog.show(requireContext(), updated -> {
                        binding.tvServerUrl.setText(updated);
                        binding.tvHealthBadge.setText("URL updated — tap Test health");
                    }));
            binding.btnTestHealth.setOnClickListener(v -> testHealth(app));
        }

        binding.btnLogout.setOnClickListener(v -> {
            app.getAuthRepository().logout();
            Intent i = new Intent(requireContext(), AuthActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
            requireActivity().finish();
        });
    }

    private void applyTheme(@NonNull AppPreferences prefs, @NonNull LecturePulseApp app, int mode) {
        app.getFeedbackManager().hapticTick(binding.getRoot());
        renderThemeCards(mode);
        prefs.setThemeMode(mode);
    }

    private void renderThemeCards(int mode) {
        styleThemeCard(binding.cardThemeSystem, binding.ivThemeSystem,
                mode != AppCompatDelegate.MODE_NIGHT_NO && mode != AppCompatDelegate.MODE_NIGHT_YES);
        styleThemeCard(binding.cardThemeLight, binding.ivThemeLight,
                mode == AppCompatDelegate.MODE_NIGHT_NO);
        styleThemeCard(binding.cardThemeDark, binding.ivThemeDark,
                mode == AppCompatDelegate.MODE_NIGHT_YES);
    }

    private void styleThemeCard(@NonNull MaterialCardView card, @NonNull android.widget.ImageView icon, boolean selected) {
        float dp = getResources().getDisplayMetrics().density;
        int primary = MaterialColors.getColor(card, androidx.appcompat.R.attr.colorPrimary);
        int primaryBg = MaterialColors.getColor(card, com.google.android.material.R.attr.colorPrimaryContainer);
        int outline = MaterialColors.getColor(card, com.google.android.material.R.attr.colorOutlineVariant);
        int cardBg = MaterialColors.getColor(card, com.google.android.material.R.attr.colorSurfaceContainerLowest);
        int muted = MaterialColors.getColor(card, com.google.android.material.R.attr.colorOnSurfaceVariant);

        card.setStrokeColor(selected ? primary : outline);
        card.setStrokeWidth(Math.round((selected ? 2f : 1f) * dp));
        card.setCardBackgroundColor(selected ? primaryBg : cardBg);
        icon.setImageTintList(ColorStateList.valueOf(selected ? primary : muted));
    }

    private void bindDoclingCard(@NonNull LecturePulseApp app, @Nullable String role) {
        if (binding == null) return;
        boolean isFaculty = "FACULTY".equalsIgnoreCase(role);
        binding.cardDocling.setVisibility(isFaculty ? View.VISIBLE : View.GONE);
        if (!isFaculty) return;

        binding.btnSetDoclingUrl.setOnClickListener(v ->
                DoclingUrlDialog.show(requireContext(), currentDoclingUrl, url -> saveDoclingUrl(app, url)));
        binding.btnCheckDocling.setOnClickListener(v -> refreshDoclingStatus(app));
        binding.btnClearDocling.setOnClickListener(v -> clearDoclingUrl(app));

        if (!doclingInitialLoaded) {
            doclingInitialLoaded = true;
            refreshDoclingStatus(app);
        }
    }

    private void setDoclingButtonsEnabled(boolean enabled) {
        if (binding == null) return;
        binding.btnSetDoclingUrl.setEnabled(enabled);
        binding.btnCheckDocling.setEnabled(enabled);
        binding.btnClearDocling.setEnabled(enabled);
    }

    private void refreshDoclingStatus(@NonNull LecturePulseApp app) {
        if (binding == null) return;
        setDoclingButtonsEnabled(false);
        binding.tvDoclingStatus.setText("Checking Docling…");
        app.getAuthRepository().fetchDoclingStatus().observe(getViewLifecycleOwner(), res -> {
            if (res.status == Resource.Status.LOADING || binding == null) return;
            setDoclingButtonsEnabled(true);
            if (res.status == Resource.Status.SUCCESS && res.data != null) {
                renderDoclingStatus(res.data, app);
            } else {
                setBadgeStyle(binding.tvDoclingStatus,
                        "Status error: " + (res.message != null ? res.message : "Failed"),
                        R.attr.cliColorConfusion, R.attr.cliColorConfusionContainer);
            }
        });
    }

    private void saveDoclingUrl(@NonNull LecturePulseApp app, @NonNull String url) {
        setDoclingButtonsEnabled(false);
        binding.tvDoclingStatus.setText("Saving tunnel URL…");
        app.getAuthRepository().updateDoclingUrl(url).observe(getViewLifecycleOwner(), res -> {
            if (res.status == Resource.Status.LOADING || binding == null) return;
            if (res.status == Resource.Status.SUCCESS && res.data != null) {
                currentDoclingUrl = res.data.doclingUrl;
                binding.tvDoclingUrl.setText(orDash(res.data.doclingUrl));
                refreshDoclingStatus(app);
            } else {
                setDoclingButtonsEnabled(true);
                setBadgeStyle(binding.tvDoclingStatus,
                        res.message != null ? res.message : "Failed to save URL",
                        R.attr.cliColorConfusion, R.attr.cliColorConfusionContainer);
            }
        });
    }

    private void clearDoclingUrl(@NonNull LecturePulseApp app) {
        setDoclingButtonsEnabled(false);
        binding.tvDoclingStatus.setText("Clearing override…");
        app.getAuthRepository().clearDoclingUrl().observe(getViewLifecycleOwner(), res -> {
            if (res.status == Resource.Status.LOADING || binding == null) return;
            if (res.status == Resource.Status.SUCCESS && res.data != null) {
                currentDoclingUrl = res.data.doclingUrl;
                refreshDoclingStatus(app);
            } else {
                setDoclingButtonsEnabled(true);
                setBadgeStyle(binding.tvDoclingStatus,
                        res.message != null ? res.message : "Failed to clear URL",
                        R.attr.cliColorConfusion, R.attr.cliColorConfusionContainer);
            }
        });
    }

    private void renderDoclingStatus(@NonNull HealthModels.DoclingStatusResponse data,
                                     @NonNull LecturePulseApp app) {
        currentDoclingUrl = data.configuredUrl;
        if (data.configuredUrl != null && !data.configuredUrl.trim().isEmpty()) {
            binding.tvDoclingUrl.setText(data.configuredUrl);
        } else {
            binding.tvDoclingUrl.setText(R.string.docling_not_configured);
        }
        String src = data.source != null ? data.source.toUpperCase() : "NONE";
        if (!data.enabled) {
            setBadgeStyle(binding.tvDoclingStatus,
                    "Disabled on server • local fallback active",
                    R.attr.cliColorNote, R.attr.cliColorNoteContainer);
        } else if (data.configuredUrl == null || data.configuredUrl.trim().isEmpty()) {
            setBadgeStyle(binding.tvDoclingStatus,
                    "No tunnel URL • local fallback active",
                    R.attr.cliColorNote, R.attr.cliColorNoteContainer);
        } else if (data.reachable) {
            setBadgeStyle(binding.tvDoclingStatus,
                    "Connected • source=" + src,
                    R.attr.cliColorLive, R.attr.cliColorLiveContainer);
            app.getFeedbackManager().playSuccess(binding.btnCheckDocling);
        } else {
            setBadgeStyle(binding.tvDoclingStatus,
                    "Unreachable • source=" + src + " (fallback active)",
                    R.attr.cliColorConfusion, R.attr.cliColorConfusionContainer);
        }
    }

    private void setBadgeStyle(@NonNull android.widget.TextView tv,
                               @NonNull String text,
                               int textColorAttr,
                               int bgColorAttr) {
        tv.setText(text);
        tv.setTextColor(MaterialColors.getColor(tv, textColorAttr));
        tv.setBackgroundTintList(ColorStateList.valueOf(MaterialColors.getColor(tv, bgColorAttr)));
    }

    private void testHealth(@NonNull LecturePulseApp app) {
        binding.btnTestHealth.setEnabled(false);
        binding.tvHealthBadge.setText("Checking /health/ready…");
        app.getAuthRepository().checkHealthReady().observe(getViewLifecycleOwner(), res -> {
            if (res.status == Resource.Status.LOADING || binding == null) return;
            binding.btnTestHealth.setEnabled(true);
            if (res.status == Resource.Status.SUCCESS && res.data != null && res.data.ok) {
                binding.tvHealthBadge.setText("Healthy • MongoDB connected (dbState=" + res.data.dbState + ")");
                binding.tvHealthBadge.setTextColor(MaterialColors.getColor(binding.tvHealthBadge, R.attr.cliColorLive));
                binding.tvHealthBadge.setBackgroundTintList(ColorStateList.valueOf(
                        MaterialColors.getColor(binding.tvHealthBadge, R.attr.cliColorLiveContainer)));
                app.getFeedbackManager().playSuccess(binding.btnTestHealth);
            } else {
                binding.tvHealthBadge.setText("Unready: " + (res.message != null ? res.message : "Failed"));
                binding.tvHealthBadge.setTextColor(MaterialColors.getColor(binding.tvHealthBadge, R.attr.cliColorConfusion));
                binding.tvHealthBadge.setBackgroundTintList(ColorStateList.valueOf(
                        MaterialColors.getColor(binding.tvHealthBadge, R.attr.cliColorConfusionContainer)));
            }
        });
    }

    private static String orDash(@Nullable String s) {
        return s == null || s.trim().isEmpty() ? "—" : s;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        doclingInitialLoaded = false;
        binding = null;
    }
}
