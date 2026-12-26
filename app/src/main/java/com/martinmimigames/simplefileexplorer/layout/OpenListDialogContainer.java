package com.martinmimigames.simplefileexplorer.layout;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import com.martinmimigames.simplefileexplorer.R;
import com.martinmimigames.simplefileexplorer.Ui;

public class OpenListDialogContainer {

    public final LinearLayout base;

    public final Button open;

    public final Button browse;

    public final Button extract;

    public final Button details;

    public final Button share;

    public final Button cancel;

    public OpenListDialogContainer(Activity activity) {
        final int pad = Ui.dp(activity, 16);
        final int gap = Ui.dp(activity, 4);

        base = new LinearLayout(activity);
        base.setOrientation(LinearLayout.VERTICAL);
        base.setPadding(pad, pad, pad, pad);
        base.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        open = createButton(activity, "Open", true, R.attr.primaryButtonText);
        browse = createButton(activity, "Browse contents", false, R.attr.foreground);
        browse.setVisibility(View.GONE);
        extract = createButton(activity, "Extract", false, R.attr.foreground);
        extract.setVisibility(View.GONE);
        details = createButton(activity, "Details", false, R.attr.foreground);
        share = createButton(activity, "Share", false, R.attr.foreground);
        cancel = createButton(activity, "Cancel", false, R.attr.textSecondary);

        add(base, open, gap);
        add(base, browse, gap);
        add(base, extract, gap);
        add(base, details, gap);
        add(base, share, gap);
        add(base, cancel, gap);
    }

    private static Button createButton(Activity activity, String text, boolean primary, int colorAttr) {
        final Button button = new Button(activity);
        button.setText(text);
        button.setTextSize(15);
        button.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        if (primary) {
            Ui.applyPrimary(button);
        } else {
            button.setTextColor(Ui.color(activity, colorAttr));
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
