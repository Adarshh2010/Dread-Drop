package app.watercheck;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.audiofx.LoudnessEnhancer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedDispatcher;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import static app.watercheck.Views.*;

public final class AlarmActivity extends Activity {
    static final String TOKEN = "alarmId";
    private static final int REQ_CAMERA = 22;
    private static volatile boolean visible;
    private static volatile boolean permissionDialogOpen;
    private static volatile boolean splitScreen;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView clock;
    private TextView banner;
    private TextView promptView;
    private TextView quoteView;
    private TextView warning;
    private ImageView skeletonView;
    private LinearLayout body;
    private android.widget.ScrollView bodyScroll;
    private EditText input;
    private Button submitButton;
    private ImageView picThumb;
    private Button picButton;
    private HalfCameraPanel cameraPanel;
    private TextToSpeech farewellTts;
    private final List<MediaPlayer> farewellPlayers = new ArrayList<>();
    private final List<LoudnessEnhancer> farewellEnhancers = new ArrayList<>();
    private boolean demo;
    private boolean resolving;
    private boolean requestingPermission;
    private long suppressReopenUntil;
    private long alarmId;

    static boolean isVisible() {
        return visible;
    }

    static boolean isPermissionDialogOpen() {
        return permissionDialogOpen;
    }

    static boolean isInSplitScreen() {
        return splitScreen;
    }

    private final Runnable reopenIfLeft = () -> {
        if (isFinishing() || resolving || visible || requestingPermission || System.currentTimeMillis() < suppressReopenUntil) {
            return;
        }
        WaterPlan plan = ReminderReceiver.load(AlarmActivity.this, System.currentTimeMillis(), ZoneId.systemDefault());
        if (plan.alarmId > 0 && plan.alarmId == alarmId && ReminderReceiver.overlayAllowed(AlarmActivity.this)) {
            try {
                startActivity(ReminderReceiver.alarmScreen(AlarmActivity.this, alarmId));
            } catch (RuntimeException ignored) { }
        }
    };

    private final Runnable countdown = new Runnable() {
        @Override public void run() {
            if (resolving) return;
            long now = System.currentTimeMillis();
            if (ReminderReceiver.load(AlarmActivity.this, now, ZoneId.systemDefault()).alarmId != alarmId) {
                finish();
                return;
            }
            long seconds = Math.max(0, now - alarmId) / 1000;
            String tag = seconds >= 40 ? "IT'S CLOSER" : (seconds >= 15 ? "STILL WAITING" : "UNANSWERED");
            clock.setText(String.format(Locale.US, "%s · %d:%02d", tag, seconds / 60, seconds % 60));
            if (body != null) {
                int top = (seconds % 2 == 0) ? Color.rgb(62, 10, 18) : Color.rgb(22, 8, 12);
                body.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{top, BACKGROUND, BACKGROUND}));
            }
            if (banner != null) {
                banner.setTextColor((seconds % 2 == 0) ? RED : SALMON);
            }
            if (skeletonView != null) {
                float zoom = 1.0f + Math.min(0.16f, seconds * 0.0035f);
                skeletonView.setScaleX(zoom);
                skeletonView.setScaleY(zoom);
                skeletonView.setTranslationX((seconds % 5 == 0) ? dp(AlarmActivity.this, 2) : 0);
            }
            if (quoteView != null) {
                quoteView.setAlpha((seconds % 4 == 0) ? 0.58f : 1.0f);
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        setVolumeControlStream(AudioManager.STREAM_ALARM);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(BACKGROUND);
        load(getIntent());
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
        }
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) return;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController bars = getWindow().getInsetsController();
            if (bars != null) {
                bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                bars.hide(WindowInsets.Type.systemBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (alarmId > 0 && (code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE
                || code == KeyEvent.KEYCODE_APP_SWITCH
                || code == KeyEvent.KEYCODE_ESCAPE)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && warning != null) {
                warning.setText("Locked. Type yes or no to silence the alarm.");
                warning.setTextColor(RED);
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        handleBack();
    }

    private void handleBack() {
        if (cameraPanel != null && cameraPanel.isOpen()) {
            cameraPanel.close();
            return;
        }
        if (input != null) {
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(), 0);
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handler.removeCallbacks(countdown);
        load(intent);
    }

    private void load(Intent intent) {
        long now = System.currentTimeMillis();
        WaterPlan plan = ReminderReceiver.load(this, now, ZoneId.systemDefault());
        demo = plan.preview;
        alarmId = intent.getLongExtra(TOKEN, 0);
        if (alarmId == 0 || alarmId != plan.alarmId) {
            ReminderReceiver.refresh(this);
            finish();
            return;
        }
        int index = demo ? 0 : plan.prompt;
        render(index, Math.max(0, plan.quoteIndex), plan.missed, WaterPlan.alarmQuote(plan.quoteIndex));
        handler.post(countdown);
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        splitScreen = isInMultiWindowMode();
        handler.removeCallbacks(reopenIfLeft);
        handler.removeCallbacks(countdown);
        if (!isFinishing()) handler.post(countdown);
        if (alarmId > 0 && !isFinishing()) {
            try {
                ReminderReceiver.beginSound(this, alarmId);
            } catch (IllegalStateException | SecurityException unavailable) {
                // The posted notification remains available if Android declines playback.
            }
            if (ReminderReceiver.pinOnAlarm(this)) {
                ActivityManager am = getSystemService(ActivityManager.class);
                if (am != null && am.getLockTaskModeState() == ActivityManager.LOCK_TASK_MODE_NONE) {
                    suppressReopenUntil = System.currentTimeMillis() + 3_000;
                    try {
                        startLockTask();
                    } catch (RuntimeException ignored) { }
                }
            }
        }
    }

    @Override public void onMultiWindowModeChanged(boolean isInMultiWindowMode, Configuration newConfig) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig);
        splitScreen = isInMultiWindowMode;
        if (isInMultiWindowMode) scheduleReopenIfAllowed();
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (cameraPanel != null && cameraPanel.isOpen()) cameraPanel.close();
        if (body != null && bodyScroll != null) {
            android.widget.FrameLayout.LayoutParams lp = (android.widget.FrameLayout.LayoutParams) body.getLayoutParams();
            if (lp != null) {
                lp.width = Views.contentWidth(this);
                body.setLayoutParams(lp);
            }
        }
    }

    @Override protected void onPause() {
        visible = false;
        if (cameraPanel != null && cameraPanel.isOpen()) cameraPanel.close();
        super.onPause();
    }

    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        scheduleReopenIfAllowed();
    }

    private void scheduleReopenIfAllowed() {
        if (!isFinishing() && !resolving && !requestingPermission && alarmId > 0 && ReminderReceiver.overlayAllowed(this)) {
            handler.removeCallbacks(reopenIfLeft);
            handler.postDelayed(reopenIfLeft, 120);
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_CAMERA) {
            requestingPermission = false;
            permissionDialogOpen = false;
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                if (cameraPanel != null) cameraPanel.open();
            } else if (warning != null) {
                warning.setText("Camera permission denied. Type yes or no to answer.");
                warning.setTextColor(MUTED);
            }
        }
    }

    private void render(int index, int quoteIdx, int missed, String lineOfEncouragement) {
        body = column(this);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(dp(this, 24), dp(this, 16), dp(this, 24), dp(this, 22));
        body.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.rgb(58, 10, 18), BACKGROUND, BACKGROUND}));
        body.setFocusableInTouchMode(true);

        LinearLayout line = row(this);
        banner = caption(this, demo ? "ALARM TEST" : "DREAD DROP · LOCKED", RED);
        line.addView(banner, new LinearLayout.LayoutParams(0, -2, 1));
        clock = text(this, "", 13, RED, "monospace");
        line.addView(clock);
        add(body, line, 0);

        skeletonView = new ImageView(this);
        int artChoice = quoteIdx % 3;
        if (artChoice == 1) {
            skeletonView.setImageResource(R.drawable.skeleton_allegory);
            skeletonView.setColorFilter(new ColorMatrixColorFilter(new float[]{
                    -1.0f, 0, 0, 0, 255,
                    0, -0.72f, 0, 0, 184,
                    0, 0, -0.68f, 0, 173,
                    0, 0, 0, 1, 0
            }));
            skeletonView.setContentDescription("Allegory of death skeleton engraving");
        } else if (artChoice == 2) {
            skeletonView.setImageResource(R.drawable.skeleton_half);
            skeletonView.setColorFilter(new ColorMatrixColorFilter(new float[]{
                    -1.0f, 0, 0, 0, 255,
                    0, -0.72f, 0, 0, 184,
                    0, 0, -0.68f, 0, 173,
                    0, 0, 0, 1, 0
            }));
            skeletonView.setContentDescription("Half human half skeleton memento mori etching");
        } else {
            skeletonView.setImageResource(R.drawable.skeleton);
            skeletonView.setContentDescription("Skeleton emerging from the dark");
        }
        skeletonView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        int screenH = getResources().getConfiguration().screenHeightDp;
        int imgHeight = screenH >= 800 ? 240 : (screenH < 650 ? 140 : 196);
        FrameLayout artBox = new FrameLayout(this);
        artBox.setClipChildren(true);
        artBox.addView(skeletonView, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams picture = new LinearLayout.LayoutParams(-1, dp(this, imgHeight));
        picture.topMargin = dp(this, 12);
        body.addView(artBox, picture);

        promptView = text(this, WaterPlan.PROMPTS[index], 31, INK, "serif");
        promptView.setTypeface(Typeface.create("serif", Typeface.BOLD));
        promptView.setGravity(Gravity.CENTER);
        add(body, promptView, 12);

        quoteView = text(this, "“" + lineOfEncouragement + "”", 15, MUTED, "serif");
        quoteView.setTypeface(Typeface.create("serif", Typeface.ITALIC));
        quoteView.setGravity(Gravity.CENTER);
        add(body, quoteView, 8);

        String dose = missed > 0 ? "300 mL per glass  ·  " + Views.glasses(missed) + " missed" : "One glass · 300 mL";
        TextView amount = text(this, dose, 14, SALMON, "sans-serif-medium");
        amount.setGravity(Gravity.CENTER);
        add(body, amount, 10);

        input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setHint("yes or no");
        input.setHintTextColor(MUTED);
        input.setTextColor(INK);
        input.setTextSize(22);
        input.setTypeface(Typeface.MONOSPACE);
        input.setGravity(Gravity.CENTER);
        input.setPadding(dp(this, 14), dp(this, 13), dp(this, 14), dp(this, 13));
        outlined(this, input, RED);
        input.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_DONE ||
                    (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                submit();
                return true;
            }
            return false;
        });
        LinearLayout answerRow = row(this);
        answerRow.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        submitButton = button(this, "Done", true, this::submit);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-2, -2);
        subLp.leftMargin = dp(this, 10);
        answerRow.addView(submitButton, subLp);
        add(body, answerRow, 14);
        warning = text(this, "Type lowercase yes or no and press Done.", 14, MUTED, "sans-serif");
        warning.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        warning.setGravity(Gravity.CENTER);
        add(body, warning, 9);

        LinearLayout camRow = row(this);
        camRow.setGravity(Gravity.CENTER);
        picThumb = new ImageView(this);
        picThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        picThumb.setVisibility(View.GONE);
        outlined(this, picThumb, SALMON);
        LinearLayout.LayoutParams thumbLp = new LinearLayout.LayoutParams(dp(this, 48), dp(this, 48));
        thumbLp.rightMargin = dp(this, 10);
        camRow.addView(picThumb, thumbLp);

        picButton = button(this, "Add water pic", false, this::openCameraSheet);
        picButton.setMinimumHeight(dp(this, 42));
        picButton.setMinHeight(dp(this, 42));
        camRow.addView(picButton, new LinearLayout.LayoutParams(-2, -2));
        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            add(body, camRow, 12);
        }

        cameraPanel = new HalfCameraPanel(this, (file, bitmap) -> {
            picThumb.setImageBitmap(bitmap);
            picThumb.setVisibility(View.VISIBLE);
            picButton.setText("Retake water pic");
            warning.setText("Water pic saved. Type yes or no and press Done.");
            warning.setTextColor(SALMON);
            input.requestFocus();
        });

        FrameLayout root = new FrameLayout(this);
        bodyScroll = screen(this, body);
        root.addView(bodyScroll, new FrameLayout.LayoutParams(-1, -1));
        root.addView(cameraPanel.view(), new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        input.requestFocus();
        input.postDelayed(() -> {
            if (input.hasFocus() && hasWindowFocus() && (cameraPanel == null || !cameraPanel.isOpen())) {
                getSystemService(InputMethodManager.class).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            }
        }, 300);
    }

    private void openCameraSheet() {
        if (input != null) {
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(), 0);
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestingPermission = true;
            permissionDialogOpen = true;
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            return;
        }
        if (cameraPanel != null) cameraPanel.open();
    }

    private void submit() {
        if (resolving) return;
        WaterPlan.Answer answer = WaterPlan.parse(input.getText().toString());
        if (answer == null) {
            warning.setText("Answer with exactly yes or no.");
            warning.setTextColor(RED);
            input.selectAll();
            return;
        }
        resolving = true;
        handler.removeCallbacks(reopenIfLeft);
        handler.removeCallbacks(countdown);
        if (cameraPanel != null && cameraPanel.isOpen()) cameraPanel.close();
        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.systemDefault();
        WaterPlan plan = ReminderReceiver.load(this, now, zone);
        if (plan.resolve(alarmId, answer, now, zone)) {
            ReminderReceiver.saveAndSchedule(this, plan);
            ReminderReceiver.dismissNotification(this);
        }
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(), 0);
        if (answer == WaterPlan.Answer.NO) {
            showNoFearAndExit();
            return;
        }
        try { stopLockTask(); } catch (RuntimeException ignored) { }
        finish();
    }

    private void showNoFearAndExit() {
        String scare = WaterPlan.NO_FAREWELLS[ThreadLocalRandom.current().nextInt(WaterPlan.NO_FAREWELLS.length)];
        input.setEnabled(false);
        if (submitButton != null) submitButton.setEnabled(false);
        if (picButton != null) picButton.setEnabled(false);
        if (banner != null) {
            banner.setText("NOT OVER");
            banner.setTextColor(RED);
        }
        if (clock != null) clock.setText("DON'T SLEEP YET");
        if (body != null) {
            body.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.rgb(88, 8, 16), BACKGROUND, BACKGROUND}));
        }
        if (promptView != null) {
            promptView.setText(scare);
            promptView.setTextColor(RED);
            promptView.setTextSize(24);
        }
        if (quoteView != null) {
            quoteView.setText("It will come back for you...");
            quoteView.setTextColor(SALMON);
        }
        if (warning != null) {
            warning.setText("Closing in 4 seconds...");
            warning.setTextColor(RED);
        }
        MediaPlayer bell = playFarewellAudio(R.raw.sfx_bell, 1.0f, 1800);
        MediaPlayer bed = playFarewellAudio(R.raw.soundbed_creepy, 0.16f, 0);
        farewellTts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS && !isFinishing() && farewellTts != null) {
                farewellTts.setAudioAttributes(ReminderReceiver.ALARM_AUDIO);
                farewellTts.setPitch(.74f);
                farewellTts.setSpeechRate(.86f);
                farewellTts.setLanguage(Locale.US);
                farewellTts.speak(scare, TextToSpeech.QUEUE_FLUSH, null, "no_farewell");
            }
        });
        handler.postDelayed(() -> {
            if (isFinishing()) return;
            if (bed != null) {
                try { bed.setVolume(1.0f, 1.0f); } catch (IllegalStateException ignored) { }
                attachFarewellBoost(bed, 2000);
            }
            if (bell != null) {
                try { bell.seekTo(0); bell.start(); } catch (IllegalStateException ignored) { }
            }
            playFarewellAudio(R.raw.sfx_creak, 1.0f, 1800);
        }, 2_900);
        handler.postDelayed(() -> {
            releaseFarewellAudio();
            try { stopLockTask(); } catch (RuntimeException ignored) { }
            finish();
        }, 4_500);
    }

    private MediaPlayer playFarewellAudio(int resId, float volume, int boostMb) {
        MediaPlayer mp = MediaPlayer.create(this, resId, ReminderReceiver.ALARM_AUDIO, 0);
        if (mp != null) {
            mp.setVolume(volume, volume);
            if (boostMb > 0) attachFarewellBoost(mp, boostMb);
            try { mp.start(); } catch (IllegalStateException ignored) { }
            farewellPlayers.add(mp);
        }
        return mp;
    }

    private void attachFarewellBoost(MediaPlayer mp, int targetMb) {
        try {
            LoudnessEnhancer boost = new LoudnessEnhancer(mp.getAudioSessionId());
            boost.setTargetGain(targetMb);
            boost.setEnabled(true);
            farewellEnhancers.add(boost);
        } catch (RuntimeException ignored) { }
    }

    private void releaseFarewellAudio() {
        for (LoudnessEnhancer boost : farewellEnhancers) {
            try { boost.release(); } catch (RuntimeException ignored) { }
        }
        farewellEnhancers.clear();
        for (MediaPlayer mp : farewellPlayers) {
            try { mp.release(); } catch (RuntimeException ignored) { }
        }
        farewellPlayers.clear();
        if (farewellTts != null) {
            try {
                farewellTts.stop();
                farewellTts.shutdown();
            } catch (RuntimeException ignored) { }
            farewellTts = null;
        }
    }

    @Override protected void onStop() {
        handler.removeCallbacks(countdown);
        scheduleReopenIfAllowed();
        super.onStop();
    }

    @Override protected void onDestroy() {
        visible = false;
        permissionDialogOpen = false;
        splitScreen = false;
        releaseFarewellAudio();
        if (cameraPanel != null) cameraPanel.close();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
