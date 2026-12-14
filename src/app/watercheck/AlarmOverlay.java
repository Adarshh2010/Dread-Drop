package app.watercheck;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import static app.watercheck.Views.*;

/**
 * Full-screen system overlay shown only when Display over other apps is granted
 * and AlarmActivity was left via Home, Recents, or tablet split-screen.
 */
final class AlarmOverlay {
    private final Context context;
    private final WindowManager windowManager;
    private View overlayView;
    private long activeToken;
    private long lastLaunchMs;

    AlarmOverlay(Context context) {
        this.context = context.getApplicationContext();
        this.windowManager = this.context.getSystemService(WindowManager.class);
    }

    void show(long token, String promptText) {
        if (windowManager == null || !ReminderReceiver.overlayAllowed(context)) return;
        long now = System.currentTimeMillis();
        if (overlayView != null && activeToken == token) {
            if (now - lastLaunchMs >= 1_500) {
                lastLaunchMs = now;
                launchAlarm(token);
            }
            return;
        }
        hide();
        activeToken = token;

        FrameLayout backdrop = new FrameLayout(context);
        backdrop.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.rgb(64, 10, 18), BACKGROUND, BACKGROUND}));

        LinearLayout root = column(context);
        root.setGravity(Gravity.CENTER);
        root.setPadding(dp(context, 28), dp(context, 36), dp(context, 28), dp(context, 36));

        add(root, caption(context, "YOU CANNOT ESCAPE THIS KNOCK", RED), 0);

        ImageView image = new ImageView(context);
        image.setImageResource(R.drawable.skeleton);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        LinearLayout.LayoutParams picLp = new LinearLayout.LayoutParams(-1, dp(context, 196));
        picLp.topMargin = dp(context, 16);
        root.addView(image, picLp);

        TextView title = text(context, promptText, 28, INK, "serif");
        title.setTypeface(Typeface.create("serif", Typeface.BOLD));
        title.setGravity(Gravity.CENTER);
        add(root, title, 16);

        TextView sub = text(context, "Drink one 300 mL glass and answer yes or no.", 15, SALMON, "sans-serif-medium");
        sub.setGravity(Gravity.CENTER);
        add(root, sub, 10);

        Button returnBtn = button(context, "Answer yes or no now", true, () -> launchAlarm(token));
        add(root, returnBtn, 22);

        backdrop.addView(root, new FrameLayout.LayoutParams(contentWidth(context), -2, Gravity.CENTER));
        backdrop.setOnClickListener(v -> launchAlarm(token));

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.OPAQUE);
        params.gravity = Gravity.CENTER;

        try {
            windowManager.addView(backdrop, params);
            overlayView = backdrop;
            lastLaunchMs = now;
            launchAlarm(token);
        } catch (RuntimeException ignored) {
            overlayView = null;
        }
    }

    void hide() {
        View view = overlayView;
        overlayView = null;
        activeToken = 0;
        if (view != null && windowManager != null) {
            try {
                windowManager.removeViewImmediate(view);
            } catch (RuntimeException ignored) { }
        }
    }

    private void launchAlarm(long token) {
        try {
            context.startActivity(ReminderReceiver.alarmScreen(context, token));
        } catch (RuntimeException ignored) { }
    }
}
