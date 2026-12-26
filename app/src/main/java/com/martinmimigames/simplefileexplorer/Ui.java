package com.martinmimigames.simplefileexplorer;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;

/**
 * Small helpers for programmatic UI built with the classic theme attributes.
 */
public final class Ui {
    private Ui() {
    }

    public static int dp(Context context, int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics());
    }

    @SuppressWarnings("deprecation")
    public static int color(Context context, int attr) {
        final TypedValue value = new TypedValue();
        if (context.getTheme().resolveAttribute(attr, value, true)) {
            if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT
                    && value.type <= TypedValue.TYPE_LAST_COLOR_INT)
                return value.data;
            if (value.resourceId != 0)
                return context.getResources().getColor(value.resourceId);
        }
        return 0xFFEDEDED;
    }

    public static int background(Context context) {
        return color(context, R.attr.background);
    }

    public static int foreground(Context context) {
        return color(context, R.attr.foreground);
    }

    public static boolean isLightTheme(Context context) {
        final int background = background(context);
        final double luminance = (0.299 * Color.red(background)
                + 0.587 * Color.green(background)
                + 0.114 * Color.blue(background)) / 255.0;
        return luminance > 0.55;
    }

    public static int mutedText(Context context) {
        return isLightTheme(context) ? 0xFF5F5F5F : 0xFFB5B5B5;
    }

    public static int secondaryText(Context context) {
        return isLightTheme(context) ? 0xFF3A3A3A : 0xFFD0D0D0;
    }

    /**
     * Thin light-gray outline row with a subtle pressed fill, used by the
     * grouped settings dialog.
     */
    public static StateListDrawable outlinedRow(Context context) {
        final float radius = dp(context, 8);
        final int strokeWidth = Math.max(1, dp(context, 1));
        final int strokeColor = 0xFFC8C8C8;

        final GradientDrawable normal = new GradientDrawable();
        normal.setShape(GradientDrawable.RECTANGLE);
        normal.setCornerRadius(radius);
        normal.setColor(Color.TRANSPARENT);
        normal.setStroke(strokeWidth, strokeColor);

        final GradientDrawable pressed = new GradientDrawable();
        pressed.setShape(GradientDrawable.RECTANGLE);
        pressed.setCornerRadius(radius);
        pressed.setColor(0x33C8C8C8);
        pressed.setStroke(strokeWidth, strokeColor);

        final StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{android.R.attr.state_focused}, pressed);
        states.addState(new int[]{}, normal);
        return states;
    }

    /**
     * Rounded panel with a subtle light-gray border for bottom action bars.
     */
    public static GradientDrawable panelBackground(Context context) {
        final GradientDrawable panel = new GradientDrawable();
        panel.setShape(GradientDrawable.RECTANGLE);
        panel.setCornerRadius(dp(context, 12));
        panel.setColor(background(context));
        panel.setStroke(Math.max(1, dp(context, 1)), 0x99C8C8C8);
        return panel;
    }
}
