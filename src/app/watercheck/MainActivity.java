package app.watercheck;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import static app.watercheck.Views.*;

public final class MainActivity extends Activity {
    private static final int REQ_NOTIF = 10;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable clock = new Runnable() {
        @Override public void run() {
            refreshStatus();
            handler.postDelayed(this, 15_000);
        }
    };
    private TextView status;
    private String feedback = "";
    private ScrollView scroll;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        ReminderReceiver.makeChannel(this);
    }

    @Override public void onResume() {
        super.onResume();
        WaterPlan plan = ReminderReceiver.refresh(this);
        if (plan.alarmId > 0) {
            render(plan);
            openAlarm(plan);
            handler.postDelayed(clock, 15_000);
            return;
        }
        if (!ReminderReceiver.allSetupGranted(this)) {
            status = null;
            renderSetupGate();
            return;
        }
        render(plan);
        handler.postDelayed(clock, 15_000);
    }

    @Override public void onPause() {
        handler.removeCallbacks(clock);
        super.onPause();
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        WaterPlan plan = ReminderReceiver.refresh(this);
        if (!ReminderReceiver.allSetupGranted(this)) {
            if (request == REQ_NOTIF &&
                    results.length > 0 && results[0] != PackageManager.PERMISSION_GRANTED) {
                feedback = "Permission denied. Tap the item or Open App Info to allow it.";
            } else {
                feedback = "";
            }
            renderSetupGate();
        } else {
            feedback = "";
            render(plan);
        }
    }

    private void render(WaterPlan plan) {
        int previousScroll = scroll == null ? 0 : scroll.getScrollY();
        LinearLayout content = column(this);
        content.setPadding(dp(this, 22), dp(this, 26), dp(this, 22), dp(this, 24));
        add(content, text(this, "Dread Drop", 34, INK, "sans-serif-black"), 0);
        

        LinearLayout card = column(this);
        card.setPadding(dp(this, 18), dp(this, 16), dp(this, 18), dp(this, 16));
        card.setBackground(tile(this, PANEL, 20));
        add(content, card, 22);
        add(card, caption(this, "TODAY", SALMON), 0);

        LinearLayout counts = row(this);
        counts.setGravity(Gravity.BOTTOM);
        TextView count = text(this, Integer.toString(plan.glasses()), 55, INK, "sans-serif-black");
        counts.addView(count);
        TextView target = text(this, " / " + Views.glasses(plan.goal), 19, MUTED, "sans-serif-medium");
        LinearLayout.LayoutParams targetParams = new LinearLayout.LayoutParams(-2, -2);
        targetParams.bottomMargin = dp(this, 7);
        counts.addView(target, targetParams);
        add(card, counts, 2);
        add(card, text(this, plan.consumedMl + " / " +
                (plan.goal * WaterPlan.GLASS_ML) + " mL · 300 mL per glass", 14, MUTED, "sans-serif"), 2);

        for (int start = 0; start < plan.goal; start += 5) {
            LinearLayout rack = row(this);
            for (int column = 0; column < 5; column++) {
                int position = start + column;
                View glass = position < plan.goal
                        ? glassIcon(position < plan.glasses(), position >= plan.glasses() && position < plan.glasses() + plan.missed)
                        : new View(this);
                rack.addView(glass, new LinearLayout.LayoutParams(0, dp(this, 42), 1));
            }
            add(card, rack, start == 0 ? 11 : 1);
        }

        String label = plan.complete() ? "Daily target reached" : plan.remainingMl() + " mL to go";
        if (plan.missed > 0) label += "  ·  " + Views.glasses(plan.missed) + " missed";
        add(card, text(this, label, 14, plan.missed > 0 ? RED : MUTED, "sans-serif-medium"), 9);

        LinearLayout controls = row(this);
        if (plan.alarmId > 0) {
            add(controls, button(this, "Answer alarm", true, () -> openAlarm(plan)), 0);
        } else {
            split(controls, button(this, "Log earlier mL", true, this::logEarlierDialog),
                    button(this, "Test alarm", false, this::testAlarm));
        }
        add(content, controls, 16);

        if (!feedback.isEmpty()) add(content, text(this, feedback, 14, MUTED, "sans-serif"), 9);

        status = text(this, statusText(plan), 15, SALMON, "sans-serif-medium");
        add(content, status, 16);
        if (plan.alarmId == 0 && !alarmSetupComplete()) {
            add(content, button(this, "Finish alarm setup", false, this::permissionsDialog), 9);
        }
        add(content, dailyCard(plan), 16);

        LinearLayout settings = column(this);
        settings.setPadding(dp(this, 15), dp(this, 15), dp(this, 15), dp(this, 15));
        settings.setBackground(tile(this, PANEL, 20));
        add(content, settings, 18);
        add(settings, caption(this, "REMINDERS", MUTED), 0);
        if (plan.alarmId == 0) {
            LinearLayout first = row(this);
            Button lockedGoal = button(this, "Goal · " + Views.glasses(plan.goal) + " (Locked)", false, () -> {
                feedback = "Daily goal is locked at 10 glasses (3,000 mL).";
                render(plan);
            });
            split(first, lockedGoal,
                    button(this, plan.smart ? "Smart pacing" : "Every " + plan.interval + " min", false, this::pacingDialog));
            add(settings, first, 12);
            LinearLayout hours = row(this);
            split(hours, button(this, "Start " + formatMinute(plan.startMinute), false, () -> editTime(true)),
                    button(this, "End " + formatMinute(plan.endMinute), false, () -> editTime(false)));
            add(settings, hours, 9);
            LinearLayout actions = row(this);
            split(actions,
                    button(this, plan.paused ? "Resume alarms" : "Pause alarms", false, this::togglePause),
                    button(this, "Pin alarm · " + (ReminderReceiver.pinOnAlarm(this) ? "On" : "Off"),
                            false, this::togglePin));
            add(settings, actions, 9);
            if (alarmSetupComplete()) add(settings, button(this, "Reminder permissions", false, this::permissionsDialog), 9);
        } else {
            add(settings, text(this, "Answer the alarm to change reminders or log earlier water.", 14, MUTED, "sans-serif"), 8);
        }
        add(content, button(this, "Artwork credit", false, this::artworkCredit), 12);

        scroll = screen(this, content);
        setContentView(scroll);
        scroll.post(() -> scroll.scrollTo(0, previousScroll));
    }

    private void refreshStatus() {
        if (status == null) return;
        WaterPlan plan = ReminderReceiver.refresh(this);
        String current = statusText(plan);
        if (!current.contentEquals(status.getText())) {
            render(plan);
            if (plan.alarmId > 0) openAlarm(plan);
        }
    }

    private String statusText(WaterPlan plan) {
        long now = System.currentTimeMillis();
        if (plan.alarmId > 0) return plan.preview ? "Alarm test active" : "Water alarm active";
        if (plan.paused) return "Reminders paused";
        if (!ReminderReceiver.notificationsAllowed(this)) return "Enable notifications to hear scheduled alarms";
        ZoneId zone = ZoneId.systemDefault();
        long next = plan.nextEvent(now, zone);
        DateTimeFormatter format = DateTimeFormatter.ofPattern("EEE, h:mm a");
        return "Next check · " + format.format(Instant.ofEpochMilli(next).atZone(zone));
    }

    private void openAlarm(WaterPlan plan) {
        startActivity(ReminderReceiver.alarmScreen(this, plan.alarmId));
    }

    private void testAlarm() {
        WaterPlan plan = ReminderReceiver.refresh(this);
        if (plan.startPreview(System.currentTimeMillis())) ReminderReceiver.saveAndSchedule(this, plan);
        if (plan.alarmId > 0) openAlarm(plan);
    }

    private void logEarlierDialog() {
        EditText amount = new EditText(this);
        amount.setInputType(InputType.TYPE_CLASS_NUMBER);
        amount.setHint("Amount in mL");
        LinearLayout form = column(this);
        form.setPadding(dp(this, 22), 0, dp(this, 22), 0);
        add(form, amount, 4);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Log water you already drank")
                .setView(form).setNegativeButton("Cancel", null).setPositiveButton("Add", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int milliliters;
            try {
                milliliters = Integer.parseInt(amount.getText().toString());
            } catch (NumberFormatException invalid) {
                amount.setError("Enter a whole number in mL.");
                return;
            }
            WaterPlan plan = ReminderReceiver.refresh(this);
            if (plan.alarmId > 0) {
                dialog.dismiss();
                render(plan);
                openAlarm(plan);
                return;
            }
            if (!plan.logEarlier(milliliters, System.currentTimeMillis(), ZoneId.systemDefault())) {
                amount.setError("Enter a valid amount greater than 0 mL.");
                return;
            }
            ReminderReceiver.saveAndSchedule(this, plan);
            feedback = "Logged " + milliliters + " mL.";
            dialog.dismiss();
            render(plan);
        }));
        dialog.show();
    }

    private String formatMinute(int value) {
        return WaterPlan.clockTime(value).format(DateTimeFormatter.ofPattern("h:mm a"));
    }

    private void editTime(boolean start) {
        WaterPlan plan = ReminderReceiver.refresh(this);
        if (plan.alarmId > 0) { openAlarm(plan); return; }
        int value = start ? plan.startMinute : plan.endMinute;
        TimePickerDialog picker = new TimePickerDialog(this, (view, hour, minute) -> {
            int selected = hour * 60 + minute;
            WaterPlan current = ReminderReceiver.refresh(this);
            if (current.alarmId > 0) { openAlarm(current); return; }
            boolean changed = current.setWindow(start ? selected : current.startMinute,
                    start ? current.endMinute : selected, System.currentTimeMillis(), ZoneId.systemDefault());
            if (!changed) {
                new AlertDialog.Builder(this).setMessage("Choose a start time before the end time on the same day.")
                        .setPositiveButton("OK", null).show();
                return;
            }
            ReminderReceiver.saveAndSchedule(this, current);
            feedback = "";
            render(current);
        }, value / 60, value % 60, android.text.format.DateFormat.is24HourFormat(this));
        picker.setTitle(start ? "Start reminders" : "End reminders");
        picker.show();
    }

    private void togglePause() {
        WaterPlan current = ReminderReceiver.refresh(this);
        if (!current.paused) {
            new AlertDialog.Builder(this)
                    .setTitle("Pause water alarms?")
                    .setMessage("Stopping reminders can break your 3 L daily water routine.")
                    .setNegativeButton("Keep alarms on", null)
                    .setPositiveButton("Pause anyway", (d, w) -> modify(plan -> plan.paused = true, ""))
                    .show();
            return;
        }
        modify(plan -> {
            plan.paused = false;
            scheduleRegular(plan);
        }, "");
    }

    private void togglePin() {
        ReminderReceiver.setPinOnAlarm(this, !ReminderReceiver.pinOnAlarm(this));
        render(ReminderReceiver.refresh(this));
    }

    private void goalDialog() {
        WaterPlan plan = ReminderReceiver.refresh(this);
        String[] labels = new String[20];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = Views.glasses(i + 1) + " · " + ((i + 1) * WaterPlan.GLASS_ML) + " mL";
        }
        new AlertDialog.Builder(this).setTitle("Daily goal")
                .setSingleChoiceItems(labels, plan.goal - 1, (dialog, which) -> {
                    modify(p -> {
                        p.changeGoal(which + 1);
                        scheduleRegular(p);
                    }, "");
                    dialog.dismiss();
                }).setNegativeButton("Cancel", null).show();
    }

    private void pacingDialog() {
        int[] minutes = {30, 45, 60, 75, 90, 120, 180};
        String[] labels = new String[minutes.length + 1];
        labels[0] = "Smart · Adjust after each glass";
        for (int i = 0; i < minutes.length; i++) labels[i + 1] = "Every " + minutes[i] + " minutes";
        new AlertDialog.Builder(this).setTitle("Reminder pacing")
                .setItems(labels, (dialog, which) -> modify(plan -> {
                    plan.smart = which == 0;
                    if (!plan.smart) plan.interval = minutes[which - 1];
                    scheduleRegular(plan);
                }, "")).setNegativeButton("Cancel", null).show();
    }

    private void scheduleRegular(WaterPlan plan) {
        if (plan.alarmId == 0) plan.scheduleRegular(System.currentTimeMillis(), ZoneId.systemDefault());
    }

    private LinearLayout dailyCard(WaterPlan plan) {
        LinearLayout card = column(this);
        card.setPadding(dp(this, 15), dp(this, 15), dp(this, 15), dp(this, 15));
        card.setBackground(tile(this, PANEL, 20));
        add(card, caption(this, plan.complete() ? "DAILY GOAL COMPLETE" : "DAILY CHECK-IN", SALMON), 0);
        add(card, text(this, WaterPlan.dailyNote(plan.day), 15, INK, "sans-serif"), 8);
        if (plan.smart && !plan.complete() && !plan.paused) {
            int expected = plan.plannedBy(System.currentTimeMillis(), ZoneId.systemDefault());
            String pace = plan.glasses() >= expected ? "On pace for your goal" : "Spread the remaining glasses out.";
            add(card, text(this, pace, 13, MUTED, "sans-serif-medium"), 8);
        }
        LinearLayout controls = row(this);
        String feeling = plan.feeling < 0 ? "How do you feel?" : "Today · " + WaterPlan.FEELINGS[plan.feeling];
        split(controls, button(this, feeling, false, this::feelingDialog),
                button(this, "Completed days", false, this::historyDialog));
        add(card, controls, 10);
        return card;
    }

    private void feelingDialog() {
        String[] choices = {"Good", "Okay", "Tired", "Clear check-in"};
        new AlertDialog.Builder(this).setTitle("How do you feel today?")
                .setItems(choices, (dialog, which) ->
                        modify(p -> p.feeling = which < WaterPlan.FEELINGS.length ? which : -1, ""))
                .setNegativeButton("Close", null).show();
    }

    private void historyDialog() {
        WaterPlan plan = ReminderReceiver.refresh(this);
        String[] days = new String[WaterPlan.HISTORY_DAYS];
        DateTimeFormatter format = DateTimeFormatter.ofPattern("EEE, d MMM");
        int completed = 0;
        for (int i = 0; i < days.length; i++) {
            long day = plan.day - i;
            ReminderReceiver.DayEntry entry = ReminderReceiver.history(this, day);
            String label = i == 0 ? "Today" : LocalDate.ofEpochDay(day).format(format);
            if (entry == null) {
                days[i] = label + " · No log";
            } else {
                boolean goalMet = entry.volumeMl >= entry.goal * WaterPlan.GLASS_ML;
                if (goalMet) completed++;
                days[i] = label + " · " + entry.volumeMl + " / " + (entry.goal * WaterPlan.GLASS_ML) + " mL"
                        + (goalMet ? " · Complete" : "")
                        + (entry.feeling < 0 ? "" : " · " + WaterPlan.FEELINGS[entry.feeling]);
            }
        }
        new AlertDialog.Builder(this).setTitle(completed + " of " + WaterPlan.HISTORY_DAYS + " days complete")
                .setItems(days, (dialog, which) -> new AlertDialog.Builder(this).setTitle(days[which])
                        .setMessage(WaterPlan.dailyNote(plan.day - which)).setPositiveButton("Close", null).show())
                .setPositiveButton("Close", null).show();
    }

    private void renderSetupGate() {
        LinearLayout content = column(this);
        content.setPadding(dp(this, 22), dp(this, 26), dp(this, 22), dp(this, 26));
        add(content, text(this, "Dread Drop", 34, INK, "sans-serif-black"), 0);
        add(content, caption(this, "MANDATORY SETUP", RED), 6);
        add(content, text(this, "Allow all required permissions below to unlock Dread Drop. "
                + "This ensures alarms wake your device, stay locked over Home, and play at full volume.",
                14, MUTED, "sans-serif"), 10);

        LinearLayout card = column(this);
        card.setPadding(dp(this, 16), dp(this, 16), dp(this, 16), dp(this, 16));
        card.setBackground(tile(this, PANEL, 20));
        add(content, card, 18);

        boolean notif = ReminderReceiver.notificationsAllowed(this);
        boolean exact = ReminderReceiver.exactAllowed(this);
        boolean full = ReminderReceiver.fullScreenAllowed(this);
        boolean overlay = ReminderReceiver.overlayAllowed(this);
        boolean battery = ReminderReceiver.batteryUnrestricted(this);

        add(card, setupStepButton("1. Notifications", notif, this::requestNotifications), 0);
        add(card, setupStepButton("2. Alarms & reminders", exact, this::requestExactAlarm), 9);
        add(card, setupStepButton("3. Full-screen alarms", full, this::requestFullScreen), 9);
        add(card, setupStepButton("4. Display over other apps", overlay, this::requestOverlay), 9);
        if (!overlay) {
            add(card, text(this, "On Android 13+, if Display over other apps is greyed out: tap App Info below → ⋮ → Allow restricted settings.",
                    12, SALMON, "sans-serif"), 6);
        }
        add(card, setupStepButton("5. Unrestricted battery", battery, this::requestBattery), 9);

        if (!feedback.isEmpty()) add(content, text(this, feedback, 13, RED, "sans-serif"), 12);

        add(content, button(this, "Grant next permission", true, () -> {
            if (!notif) requestNotifications();
            else if (!exact) requestExactAlarm();
            else if (!full) requestFullScreen();
            else if (!overlay) requestOverlay();
            else if (!battery) requestBattery();
        }), 18);

        add(content, button(this, "Open App Info (Restricted settings)", false,
                () -> openPackageSetting(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)), 10);

        scroll = screen(this, content);
        setContentView(scroll);
    }

    private Button setupStepButton(String title, boolean granted, Runnable action) {
        Button b = button(this, (granted ? "✓ " : "Tap to allow · ") + title, false, action);
        if (granted) b.setTextColor(SALMON);
        return b;
    }

    private void requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                !getPreferences(MODE_PRIVATE).getBoolean("reqNotif", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("reqNotif", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        } catch (android.content.ActivityNotFoundException unavailable) {
            openPackageSetting(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        }
    }

    private void requestExactAlarm() {
        if (Build.VERSION.SDK_INT >= 31) openPackageSetting(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
    }

    private void requestFullScreen() {
        if (Build.VERSION.SDK_INT >= 34) openPackageSetting(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT);
    }

    private void requestOverlay() {
        openPackageSetting(Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
    }

    private void requestBattery() {
        openPackageSetting(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
    }

    private boolean alarmSetupComplete() {
        return ReminderReceiver.allSetupGranted(this);
    }

    private void permissionsDialog() {
        String[] labels = {
                "Notifications · " + (ReminderReceiver.notificationsAllowed(this) ? "Allowed" : "Off"),
                "Alarms & reminders · " + (ReminderReceiver.exactAllowed(this) ? "Allowed" : "Approximate"),
                "Full-screen alarms · " + (ReminderReceiver.fullScreenAllowed(this) ? "Allowed" : "Off"),
                "Display over other apps · " + (ReminderReceiver.overlayAllowed(this) ? "Allowed" : "Off"),
                "Unrestricted battery · " + (ReminderReceiver.batteryUnrestricted(this) ? "Allowed" : "Restricted"),
                "App pinning · Open Security settings"
        };
        new AlertDialog.Builder(this).setTitle("Reminder permissions")
                .setItems(labels, (dialog, which) -> {
                    if (which == 0) requestNotifications();
                    else if (which == 1) requestExactAlarm();
                    else if (which == 2) requestFullScreen();
                    else if (which == 3) requestOverlay();
                    else if (which == 4) requestBattery();
                    else openSetting(Settings.ACTION_SECURITY_SETTINGS);
                }).setNegativeButton("Close", null).show();
    }

    private void openSetting(String action) {
        try {
            startActivity(new Intent(action));
        } catch (android.content.ActivityNotFoundException unavailable) {
            openPackageSetting(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        }
    }

    private void openPackageSetting(String action) {
        Uri app = Uri.parse("package:" + getPackageName());
        try {
            startActivity(new Intent(action, app));
        } catch (android.content.ActivityNotFoundException unavailable) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app));
        }
    }

    private void artworkCredit() {
        new AlertDialog.Builder(this).setTitle("Artwork")
                .setMessage(getString(R.string.artwork_credit))
                .setPositiveButton("Close", null).show();
    }

    private void modify(java.util.function.Consumer<WaterPlan> change, String text) {
        WaterPlan plan = ReminderReceiver.refresh(this);
        if (plan.alarmId > 0) {
            render(plan);
            openAlarm(plan);
            return;
        }
        change.accept(plan);
        ReminderReceiver.saveAndSchedule(this, plan);
        feedback = text;
        render(plan);
    }

    private ImageView glassIcon(boolean full, boolean missed) {
        ImageView glass = new ImageView(this);
        glass.setImageResource(full ? R.drawable.glass_filled : R.drawable.glass_empty);
        glass.setImageTintList(ColorStateList.valueOf(full ? SALMON : missed ? RED : MUTED));
        glass.setScaleType(ImageView.ScaleType.FIT_CENTER);
        glass.setPadding(dp(this, 2), dp(this, 4), dp(this, 2), dp(this, 4));
        glass.setContentDescription(full ? "Drunk glass" : missed ? "Missed glass" : "Remaining glass");
        glass.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        return glass;
    }
}
