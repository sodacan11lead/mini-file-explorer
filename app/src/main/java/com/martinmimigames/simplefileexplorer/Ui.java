package com.martinmimigames.simplefileexplorer;

import android.content.Context;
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
}
