package com.lecturepulse.app.core;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.lecturepulse.app.R;

/**
 * Tactile audio + haptic feedback manager backed by SoundPool.
 * Automatically respects Android ringer/silent mode and in-app preference toggles.
 */
public final class FeedbackManager {

    private final AppPreferences prefs;
    private final AudioManager audioManager;
    private final SoundPool soundPool;
    private final int sndSend;
    private final int sndJoin;
    private final int sndAlert;
    private final int sndSuccess;

    public FeedbackManager(@NonNull Context context, @NonNull AppPreferences prefs) {
        Context app = context.getApplicationContext();
        this.prefs = prefs;
        this.audioManager = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);

        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();

        this.soundPool = new SoundPool.Builder()
                .setMaxStreams(3)
                .setAudioAttributes(attrs)
                .build();

        this.sndSend = soundPool.load(app, R.raw.snd_send, 1);
        this.sndJoin = soundPool.load(app, R.raw.snd_join, 1);
        this.sndAlert = soundPool.load(app, R.raw.snd_alert, 1);
        this.sndSuccess = soundPool.load(app, R.raw.snd_success, 1);
    }

    public void playSend(@Nullable View view) {
        hapticConfirm(view);
        playSound(sndSend, 0.45f);
    }

    public void playJoin(@Nullable View view) {
        hapticConfirm(view);
        playSound(sndJoin, 0.50f);
    }

    public void playAlert(@Nullable View view) {
        hapticReject(view);
        playSound(sndAlert, 0.55f);
    }

    public void playSuccess(@Nullable View view) {
        hapticConfirm(view);
        playSound(sndSuccess, 0.50f);
    }

    public void hapticTick(@Nullable View view) {
        if (view != null && prefs.isHapticsEnabled()) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
    }

    private void hapticConfirm(@Nullable View view) {
        if (view == null || !prefs.isHapticsEnabled()) {
            return;
        }
        int constant = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? HapticFeedbackConstants.CONFIRM
                : HapticFeedbackConstants.VIRTUAL_KEY;
        view.performHapticFeedback(constant);
    }

    private void hapticReject(@Nullable View view) {
        if (view == null || !prefs.isHapticsEnabled()) {
            return;
        }
        int constant = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? HapticFeedbackConstants.REJECT
                : HapticFeedbackConstants.LONG_PRESS;
        view.performHapticFeedback(constant);
    }

    private void playSound(int soundId, float volume) {
        if (!prefs.isSoundEnabled() || soundId == 0) {
            return;
        }
        if (audioManager != null && audioManager.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) {
            return;
        }
        soundPool.play(soundId, volume, volume, 1, 0, 1.0f);
    }
}
