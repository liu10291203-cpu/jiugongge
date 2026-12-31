package app.jiugong.ime;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.widget.TextView;

final class Style {
    final Context context;
    private final ThemeColors colors;
    private final boolean night;

    Style(Context context) {
        this.context = context;
        Configuration configuration = context.getResources().getConfiguration();
        night = ThemeColors.isNight(configuration.uiMode);
        colors = ThemeColors.forNight(night);
    }
    boolean themeChanged(int uiMode) { return night != ThemeColors.isNight(uiMode); }
    int ink() { return colors.ink; }
    int muted() { return colors.muted; }
    int accent() { return colors.accent; }
    int danger() { return night ? 0xffff9690 : 0xffb3261e; }
    int onAccent() { return colors.onAccent; }
    int surface() { return colors.surface; }
    int panel() { return colors.panel; }
    int alt() { return colors.alt; }
    // The regular night alt is lighter than key. English function keys stay darker.
    int englishFunction() { return night ? colors.surface : colors.alt; }
    int keySurface() { return colors.key; }
    int pressed(int background) { return colors.pressed(background); }
    int candidateStripe() { return colors.candidateStripe; }
    int candidateDivider() { return colors.candidateDivider; }
    int guideSecondary() { return colors.secondary; }
    int dp(int n) { return Math.round(n * context.getResources().getDisplayMetrics().density); }

    TextView text(String label, int size, int color) {
        TextView v = new TextView(context);
        v.setText(label);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER);
        v.setIncludeFontPadding(false);
        v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return v;
    }

    GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    StateListDrawable key(int color, int radius) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, round(colors.pressed(color), radius));
        s.addState(new int[0], round(color, radius));
        return s;
    }
}
