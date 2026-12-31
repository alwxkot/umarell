package org.locallecture.recorder;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

/**
 * Subtle Nothing OS-style tactile feedback.
 * Strictly muted whenever RecordingService.isRecording() is active so motor vibration
 * never leaks into the microphone recording.
 */
final class Haptics {
    static final String PREF_ENABLED = "haptics_enabled";

    static boolean isEnabled(Context c) {
        if (c == null) return false;
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        return p.getBoolean(PREF_ENABLED, true);
    }

    static boolean isEnabled(SharedPreferences p) {
        return p == null || p.getBoolean(PREF_ENABLED, true);
    }

    static void setEnabled(SharedPreferences p, boolean enabled) {
        if (p != null) p.edit().putBoolean(PREF_ENABLED, enabled).apply();
    }

    /** Returns true only when enabled AND no active recording could pick up vibration noise. */
    static boolean canVibrate(Context c) {
        if (c == null) return false;
        if (RecordingService.isRecording()) return false;
        return isEnabled(c);
    }

    static void tick(Context c) {
        if (!canVibrate(c)) return;
        if (Build.VERSION.SDK_INT >= 29) vibratePredefined(c, VibrationEffect.EFFECT_TICK, 8, 55);
        else vibrateOneShot(c, 8, 55);
    }

    static void click(Context c) {
        if (!canVibrate(c)) return;
        if (Build.VERSION.SDK_INT >= 29) vibratePredefined(c, VibrationEffect.EFFECT_CLICK, 14, 95);
        else vibrateOneShot(c, 14, 95);
    }

    static void confirm(Context c) {
        if (!canVibrate(c)) return;
        if (Build.VERSION.SDK_INT >= 29) vibratePredefined(c, VibrationEffect.EFFECT_DOUBLE_CLICK, 18, 115);
        else vibrateOneShot(c, 18, 115);
    }

    static void heavy(Context c) {
        if (!canVibrate(c)) return;
        if (Build.VERSION.SDK_INT >= 29) vibratePredefined(c, VibrationEffect.EFFECT_HEAVY_CLICK, 24, 150);
        else vibrateOneShot(c, 24, 150);
    }

    private static Vibrator vibrator(Context c) {
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager vm = c.getSystemService(VibratorManager.class);
                return vm != null ? vm.getDefaultVibrator() : null;
            }
            @SuppressWarnings("deprecation")
            Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            return v;
        } catch (Exception e) {
            return null;
        }
    }

    private static void vibratePredefined(Context c, int effectId, long fallbackMs, int fallbackAmp) {
        try {
            Vibrator v = vibrator(c);
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 29) {
                v.vibrate(VibrationEffect.createPredefined(effectId));
            } else {
                vibrateOneShot(c, fallbackMs, fallbackAmp);
            }
        } catch (Exception ignored) {}
    }

    private static void vibrateOneShot(Context c, long ms, int amplitude) {
        try {
            Vibrator v = vibrator(c);
            if (v == null || !v.hasVibrator()) return;
            int amp = v.hasAmplitudeControl() ? Math.max(1, Math.min(255, amplitude)) : VibrationEffect.DEFAULT_AMPLITUDE;
            v.vibrate(VibrationEffect.createOneShot(ms, amp));
        } catch (Exception ignored) {}
    }
}
