package app.watercheck;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import java.time.ZoneId;

public final class ReminderReceiver extends BroadcastReceiver {
    static final String EVENT = "app.watercheck.REMINDER";
    static final String NAG_EVENT = "app.watercheck.NAG";
    static final String DISMISS_EVENT = "app.watercheck.DISMISS";
    static final String CHANNEL = "water_alarm";
    static final int NOTIFICATION_ID = 300;
    static final long NAG_INTERVAL_MS = 8_000;
    static final int FLAGS = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
    static final AudioAttributes ALARM_AUDIO = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build();

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        WaterPlan plan = refresh(context);
        if (plan.alarmId <= 0 || !notificationsAllowed(context)) return;
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            makeChannel(context);
            postFallback(context, plan, true);
        } else if (NAG_EVENT.equals(action) || DISMISS_EVENT.equals(action)) {
            makeChannel(context);
            try {
                beginSound(context, plan.alarmId);
            } catch (IllegalStateException | SecurityException ignored) { }
            postFallback(context, plan, true);
            if (overlayAllowed(context) && !AlarmActivity.isVisible()) {
                try {
                    context.startActivity(alarmScreen(context, plan.alarmId));
                } catch (RuntimeException ignored) { }
            }
        }
    }

    static WaterPlan refresh(Context context) {
        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.systemDefault();
        WaterPlan plan = load(context, now, zone);
        if (notificationsAllowed(context) && plan.ring(now, zone)) {
            save(context, plan);
            notifyAlarm(context, plan);
        }
        saveAndSchedule(context, plan);
        return plan;
    }

    static WaterPlan load(Context context, long now, ZoneId zone) {
        SharedPreferences prefs = context.getSharedPreferences("water_check", Context.MODE_PRIVATE);
        WaterPlan plan = new WaterPlan(now, zone);
        plan.day = prefs.getLong("day", plan.day);
        plan.due = prefs.getLong("due", plan.due);
        plan.alarmId = prefs.getLong("alarmId", 0);
        plan.consumedMl = prefs.getInt("consumedMl", prefs.getInt("drank", 0) * WaterPlan.GLASS_ML);
        plan.missed = prefs.getInt("missed", 0);
        plan.prompt = prefs.getInt("prompt", -1);
        plan.quoteIndex = prefs.getInt("quoteIndex", -1);
        plan.goal = prefs.getInt("goal", WaterPlan.DEFAULT_GOAL);
        plan.interval = prefs.getInt("interval", 60);
        plan.paused = prefs.getBoolean("paused", false);
        plan.startMinute = prefs.getInt("startMinute", WaterPlan.DEFAULT_START);
        plan.endMinute = prefs.getInt("endMinute", WaterPlan.DEFAULT_END);
        plan.preview = prefs.getBoolean("preview", false);
        plan.smart = prefs.getBoolean("smart", true);
        plan.feeling = prefs.getInt("feeling", -1);
        plan.rollDay(now, zone);
        if (!prefs.contains("startMinute") && plan.alarmId == 0) plan.scheduleRegular(now, zone);
        return plan;
    }

    static void saveAndSchedule(Context context, WaterPlan plan) {
        save(context, plan);
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        long now = System.currentTimeMillis();
        PendingIntent event = alarmPendingIntent(context, EVENT, 1);
        long next = plan.nextEvent(now, ZoneId.systemDefault());
        if (next == 0 || !notificationsAllowed(context)) {
            manager.cancel(event);
        } else {
            scheduleExactOrIdle(context, manager, next, event);
        }
        PendingIntent nag = alarmPendingIntent(context, NAG_EVENT, 4);
        if (plan.alarmId > 0 && notificationsAllowed(context)) {
            scheduleExactOrIdle(context, manager, now + NAG_INTERVAL_MS, nag);
        } else {
            manager.cancel(nag);
        }
    }

    private static PendingIntent alarmPendingIntent(Context context, String action, int requestCode) {
        Intent intent = new Intent(context, ReminderReceiver.class).setAction(action);
        return PendingIntent.getBroadcast(context, requestCode, intent, FLAGS);
    }

    private static void scheduleExactOrIdle(Context context, AlarmManager manager, long when, PendingIntent target) {
        try {
            if (exactAllowed(context)) {
                Intent dashboard = new Intent(context, MainActivity.class);
                PendingIntent show = PendingIntent.getActivity(context, 3, dashboard, FLAGS);
                manager.setAlarmClock(new AlarmManager.AlarmClockInfo(when, show), target);
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, target);
            }
        } catch (SecurityException exception) {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, target);
        }
    }

    private static void save(Context context, WaterPlan p) {
        int slot = WaterPlan.historySlot(p.day);
        context.getSharedPreferences("water_check", Context.MODE_PRIVATE).edit()
                .putLong("day", p.day).putLong("due", p.due).putLong("alarmId", p.alarmId)
                .putInt("consumedMl", p.consumedMl).putInt("missed", p.missed).putInt("prompt", p.prompt)
                .putInt("goal", p.goal).putInt("interval", p.interval).putInt("quoteIndex", p.quoteIndex)
                .putBoolean("paused", p.paused).putBoolean("preview", p.preview)
                .putInt("startMinute", p.startMinute).putInt("endMinute", p.endMinute)
                .putBoolean("smart", p.smart).putInt("feeling", p.feeling)
                .putLong("historyDay" + slot, p.day).putInt("historyMl" + slot, p.consumedMl)
                .putInt("historyGoal" + slot, p.goal).putInt("historyFeeling" + slot, p.feeling).apply();
    }

    static boolean pinOnAlarm(Context context) {
        return context.getSharedPreferences("water_check", Context.MODE_PRIVATE).getBoolean("pinOnAlarm", false);
    }

    static void setPinOnAlarm(Context context, boolean enabled) {
        context.getSharedPreferences("water_check", Context.MODE_PRIVATE).edit()
                .putBoolean("pinOnAlarm", enabled).apply();
    }

    static final class DayEntry {
        final int volumeMl;
        final int goal;
        final int feeling;

        DayEntry(int volumeMl, int goal, int feeling) {
            this.volumeMl = volumeMl;
            this.goal = goal;
            this.feeling = feeling;
        }
    }

    static DayEntry history(Context context, long day) {
        SharedPreferences prefs = context.getSharedPreferences("water_check", Context.MODE_PRIVATE);
        int slot = WaterPlan.historySlot(day);
        if (prefs.getLong("historyDay" + slot, Long.MIN_VALUE) != day) return null;
        return new DayEntry(prefs.getInt("historyMl" + slot,
                prefs.getInt("historyGlasses" + slot, 0) * WaterPlan.GLASS_ML),
                prefs.getInt("historyGoal" + slot, WaterPlan.DEFAULT_GOAL),
                prefs.getInt("historyFeeling" + slot, -1));
    }

    static boolean exactAllowed(Context context) {
        return Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    static boolean notificationsAllowed(Context context) {
        return context.getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    static boolean fullScreenAllowed(Context context) {
        return Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager.class).canUseFullScreenIntent();
    }

    static boolean overlayAllowed(Context context) {
        return Settings.canDrawOverlays(context);
    }

    static boolean batteryUnrestricted(Context context) {
        PowerManager pm = context.getSystemService(PowerManager.class);
        return pm == null || pm.isIgnoringBatteryOptimizations(context.getPackageName());
    }

    static boolean cameraAllowed(Context context) {
        if (!context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) return true;
        return context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean allSetupGranted(Context context) {
        return notificationsAllowed(context)
                && exactAllowed(context)
                && fullScreenAllowed(context)
                && overlayAllowed(context)
                && batteryUnrestricted(context);
    }

    static void makeChannel(Context context) {
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Water alarms", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("Sound and lock-screen prompts for your water reminders");
        channel.setSound(Uri.parse("android.resource://" + context.getPackageName() + "/raw/knock"), ALARM_AUDIO);
        channel.enableVibration(true);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    private static void notifyAlarm(Context context, WaterPlan plan) {
        makeChannel(context);
        if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        try {
            beginSound(context, plan.alarmId);
        } catch (IllegalStateException | SecurityException unavailable) {
            postFallback(context, plan, true);
        }
    }

    static void postFallback(Context context, WaterPlan plan, boolean insistent) {
        Notification alarm = buildAlarm(context, plan, insistent);
        if (insistent) {
            alarm.flags = (alarm.flags & ~Notification.FLAG_ONLY_ALERT_ONCE) | Notification.FLAG_INSISTENT;
        }
        context.getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, alarm);
    }

    static void beginSound(Context context, long token) {
        context.startForegroundService(new Intent(context, AlarmService.class).putExtra(AlarmActivity.TOKEN, token));
    }

    static Notification buildAlarm(Context context, WaterPlan plan, boolean insistent) {
        PendingIntent open = PendingIntent.getActivity(context, 2, alarmScreen(context, plan.alarmId), FLAGS);
        PendingIntent onDismiss = alarmPendingIntent(context, DISMISS_EVENT, 5);
        Notification.Builder alarm = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.drop_notification).setContentTitle("Dread Drop")
                .setContentText(plan.preview ? "Alarm test. Open and type yes or no to end."
                        : "Did you drink one 300 mL glass? Open to answer.")
                .setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(Notification.CATEGORY_ALARM)
                .setContentIntent(open).setDeleteIntent(onDismiss)
                .setOnlyAlertOnce(!insistent).setOngoing(true).setAutoCancel(false);
        if ((!plan.preview || insistent) && fullScreenAllowed(context)) alarm.setFullScreenIntent(open, true);
        return alarm.build();
    }

    static Intent alarmScreen(Context context, long token) {
        return new Intent(context, AlarmActivity.class).putExtra(AlarmActivity.TOKEN, token)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    static void dismissNotification(Context context) {
        context.getSystemService(AlarmManager.class).cancel(alarmPendingIntent(context, NAG_EVENT, 4));
        context.stopService(new Intent(context, AlarmService.class));
        context.getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
    }
}
