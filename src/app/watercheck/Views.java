package app.watercheck;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

final class Views {
    static final int BACKGROUND = Color.rgb(16, 12, 16);
    static final int PANEL = Color.rgb(38, 25, 33);
    static final int PANEL_SOFT = Color.rgb(49, 32, 41);
    static final int INK = Color.rgb(255, 240, 233);
    static final int MUTED = Color.rgb(218, 188, 192);
    static final int RED = Color.rgb(255, 120, 123);
    static final int SALMON = Color.rgb(255, 174, 158);

    static int dp(Context c, float n) { return Math.round(n * c.getResources().getDisplayMetrics().density); }

    static GradientDrawable tile(Context c, int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radius));
        return d;
    }

    static void outlined(Context c, android.view.View view, int color) {
        GradientDrawable d = tile(c, PANEL, 14);
        d.setStroke(dp(c, 1), color);
        view.setBackground(d);
    }

    static LinearLayout column(Context c) {
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        return root;
    }

    static LinearLayout row(Context c) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    static int contentWidth(Context c) {
        return c.getResources().getConfiguration().screenWidthDp >= 640 ? dp(c, 560) : -1;
    }

    static ScrollView screen(Context c, LinearLayout content) {
        ScrollView scroll = new ScrollView(c);
        scroll.setBackgroundColor(BACKGROUND);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setFitsSystemWindows(true);
        ScrollView.LayoutParams lp = new ScrollView.LayoutParams(contentWidth(c), -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        scroll.addView(content, lp);
        return scroll;
    }

    static void add(LinearLayout into, android.view.View view, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(into.getContext(), top);
        into.addView(view, p);
    }

    static TextView text(Context c, String value, int size, int color, String font) {
        TextView t = new TextView(c);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(font, Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        t.setLineSpacing(dp(c, 2), 1);
        return t;
    }

    static TextView caption(Context c, String value, int color) {
        TextView label = text(c, value, 12, color, "sans-serif-medium");
        label.setLetterSpacing(.14f);
        return label;
    }

    static Button button(Context c, String value, boolean filled, Runnable onClick) {
        Button b = new Button(c);
        b.setText(value);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(filled ? BACKGROUND : INK);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setMinimumHeight(dp(c, 48));
        b.setMinHeight(dp(c, 48));
        b.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
        int color = filled ? SALMON : PANEL_SOFT;
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40663338), tile(c, color, 13), null));
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    static void split(LinearLayout row, android.view.View left, android.view.View right) {
        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        p.leftMargin = dp(row.getContext(), 10);
        row.addView(right, p);
    }

    static String glasses(int count) { return count + (count == 1 ? " glass" : " glasses"); }
}
