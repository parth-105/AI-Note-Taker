package com.lecturepulse.app.ui.common;

import android.content.Context;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.widget.FrameLayout;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.lecturepulse.app.R;
import com.lecturepulse.app.databinding.ViewEmptyStateBinding;

/**
 * Reusable empty / offline / error state with clean vector illustration and retry action.
 */
public class EmptyStateView extends FrameLayout {

    private ViewEmptyStateBinding binding;

    public EmptyStateView(@NonNull Context context) {
        super(context);
        init(context);
    }

    public EmptyStateView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public EmptyStateView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(@NonNull Context context) {
        binding = ViewEmptyStateBinding.inflate(LayoutInflater.from(context), this, true);
    }

    public void show(@DrawableRes int iconRes,
                     @NonNull String title,
                     @NonNull String body,
                     @Nullable String actionLabel,
                     @Nullable OnClickListener actionClick) {
        binding.ivEmptyIcon.setImageResource(iconRes);
        binding.tvEmptyTitle.setText(title);
        binding.tvEmptyBody.setText(body);
        if (actionLabel != null && actionClick != null) {
            binding.btnEmptyAction.setVisibility(VISIBLE);
            binding.btnEmptyAction.setText(actionLabel);
            binding.btnEmptyAction.setOnClickListener(actionClick);
        } else {
            binding.btnEmptyAction.setVisibility(GONE);
        }
        setVisibility(VISIBLE);
    }

    public void showError(@NonNull String message, @NonNull OnClickListener onRetry) {
        boolean offline = message.toLowerCase().contains("reach server")
                || message.toLowerCase().contains("connection");
        show(
                offline ? R.drawable.ic_illust_offline : R.drawable.ic_illust_error,
                offline ? "Server unreachable" : "Something went wrong",
                message,
                "Retry",
                onRetry
        );
    }

    public void hide() {
        setVisibility(GONE);
    }
}
