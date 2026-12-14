package app.watercheck;

import android.app.Service;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import java.time.ZoneId;

public final class AlarmService extends Service {
    private static final long WATCHDOG_MS = 250;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AlarmSound sound;
    private AlarmOverlay overlay;
    private PowerManager.WakeLock wakeLock;
    private Vibrator vibrator;
    private long token;
    private int ticks;
    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            WaterPlan plan = ReminderReceiver.load(AlarmService.this, System.currentTimeMillis(), ZoneId.systemDefault());
            if (token == 0 || plan.alarmId != token) {
                stopSelf();
                return;
            }
            if (++ticks % 4 == 0) {
                enforceAlarmVolume(plan.preview);
                if (sound != null) sound.ensurePlaying();
            }
            if (overlay != null) {
                if ((AlarmActivity.isVisible() && !AlarmActivity.isInSplitScreen()) || AlarmActivity.isPermissionDialogOpen()) {
                    overlay.hide();
                } else if (ReminderReceiver.overlayAllowed(AlarmService.this)) {
                    String prompt = WaterPlan.PROMPTS[plan.preview ? 0 : Math.max(0, plan.prompt) % WaterPlan.PROMPTS.length];
                    overlay.show(token, prompt);
                }
            }
            handler.postDelayed(this, WATCHDOG_MS);
        }
    };

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        long requested = intent == null ? 0 : intent.getLongExtra(AlarmActivity.TOKEN, 0);
        long now = System.currentTimeMillis();
        WaterPlan plan = ReminderReceiver.load(this, now, ZoneId.systemDefault());
        if (requested == 0 || requested != plan.alarmId) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        startForeground(ReminderReceiver.NOTIFICATION_ID, ReminderReceiver.buildAlarm(this, plan, false));
        enforceAlarmVolume(plan.preview);
        if (overlay != null && AlarmActivity.isVisible()) overlay.hide();
        if (token == requested && sound != null) {
            sound.ensurePlaying();
            return START_REDELIVER_INTENT;
        }
        stopAudio();
        token = requested;
        if (overlay == null) overlay = new AlarmOverlay(this);
        acquireWakeLock();
        startVibration();
        sound = new AlarmSound(this, plan.preview ? 0 : plan.prompt, plan.missed);
        sound.start();
        handler.removeCallbacks(watchdog);
        handler.postDelayed(watchdog, WATCHDOG_MS);
        return START_REDELIVER_INTENT;
    }

    private void acquireWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) return;
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm == null) return;
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "app.watercheck:alarm");
        wakeLock.setReferenceCounted(false);
        try { wakeLock.acquire(10 * 60_000L); } catch (RuntimeException ignored) { }
    }

    @SuppressWarnings("deprecation")
    private void startVibration() {
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager vm = getSystemService(VibratorManager.class);
                vibrator = vm == null ? null : vm.getDefaultVibrator();
            } else {
                vibrator = getSystemService(Vibrator.class);
            }
            if (vibrator == null || !vibrator.hasVibrator()) return;
            long[] pattern = {0, 140, 120, 200, 1100};
            VibrationEffect effect = VibrationEffect.createWaveform(pattern, 0);
            if (Build.VERSION.SDK_INT >= 33) {
                VibrationAttributes attrs = new VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_ALARM).build();
                vibrator.vibrate(effect, attrs);
            } else {
                vibrator.vibrate(effect, ReminderReceiver.ALARM_AUDIO);
            }
        } catch (RuntimeException ignored) { }
    }

    private void enforceAlarmVolume(boolean preview) {
        AudioManager audio = getSystemService(AudioManager.class);
        if (audio == null) return;
        try {
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM);
            int minFloor = Math.max(1, Math.round(max * (preview ? 0.85f : 0.95f)));
            int current = audio.getStreamVolume(AudioManager.STREAM_ALARM);
            if (current < minFloor) {
                audio.setStreamVolume(AudioManager.STREAM_ALARM, minFloor, 0);
            }
        } catch (SecurityException | IllegalArgumentException ignored) { }
    }

    private void stopAudio() {
        if (sound != null) sound.stop();
        sound = null;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (overlay != null) overlay.hide();
        if (vibrator != null) {
            try { vibrator.cancel(); } catch (RuntimeException ignored) { }
        }
        if (wakeLock != null && wakeLock.isHeld()) {
            try { wakeLock.release(); } catch (RuntimeException ignored) { }
        }
        stopAudio();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
