package com.martinmimigames.simplefileexplorer;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.widget.Button;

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

    public static int drawableRes(Context context, int attr) {
        final TypedValue value = new TypedValue();
        if (context.getTheme().resolveAttribute(attr, value, true))
            return value.resourceId;
        return 0;
    }

    public static void applyPrimary(Button button) {
        final Context context = button.getContext();
        button.setBackgroundResource(drawableRes(context, R.attr.primaryButtonBackground));
        button.setTextColor(color(context, R.attr.primaryButtonText));
    }

    /**
     * Thin light-gray outlined row used by popup option lists.
     */
    public static StateListDrawable outlinedRow(Context context) {
        final float radius = dp(context, 10);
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
}
