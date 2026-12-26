package com.martinmimigames.simplefileexplorer.layout;

import android.app.Activity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.martinmimigames.simplefileexplorer.R;
import com.martinmimigames.simplefileexplorer.Ui;

/**
 * Dialog content shown when a pasted item already exists in the destination.
 */
public final class PasteConflictDialogContainer {

    public final LinearLayout base;
    public final TextView message;
    public final Button replace;
    public final Button keepBoth;
    public final Button skip;
    public final Button cancel;

    public PasteConflictDialogContainer(Activity activity, String text) {
        final int pad = Ui.dp(activity, 20);
        final int gap = Ui.dp(activity, 4);

        base = new LinearLayout(activity);
        base.setOrientation(LinearLayout.VERTICAL);
        base.setPadding(pad, pad, pad, pad);
        base.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        message = new TextView(activity);
        message.setText(text);
        message.setTextSize(15);
        message.setTextColor(Ui.color(activity, R.attr.textSecondary));
        message.setLineSpacing(Ui.dp(activity, 4), 1f);
        final LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        messageParams.bottomMargin = Ui.dp(activity, 12);
        message.setLayoutParams(messageParams);
        base.addView(message);

        replace = createButton(activity, "Replace", true, R.attr.primaryButtonText);
        keepBoth = createButton(activity, "Keep both", false, R.attr.foreground);
        skip = createButton(activity, "Skip", false, R.attr.foreground);
        cancel = createButton(activity, "Cancel", false, R.attr.textSecondary);

        add(base, replace, gap);
        add(base, keepBoth, gap);
        add(base, skip, gap);
        add(base, cancel, gap);
    }

    private static Button createButton(Activity activity, String text, boolean primary, int colorAttr) {
        final Button button = new Button(activity);
        button.setText(text);
        button.setTextSize(15);
        button.setAllCaps(false);
        button.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        if (primary) {
            Ui.applyPrimary(button);
        } else {
            button.setTextColor(Ui.color(activity, colorAttr));
            button.setBackgroundResource(Ui.drawableRes(activity, R.attr.ghostBackground));
        }
        return button;
    }

    private static void add(LinearLayout parent, Button button, int gap) {
        final LinearLayout.LayoutParams params =
                (LinearLayout.LayoutParams) button.getLayoutParams();
        params.topMargin = gap;
        parent.addView(button);
    }
}
