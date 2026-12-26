package com.martinmimigames.simplefileexplorer.layout;

import android.app.Activity;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.martinmimigames.simplefileexplorer.R;
import com.martinmimigames.simplefileexplorer.Ui;

/**
 * Scrollable grouped settings panel: appearance, browsing and storage.
 */
public final class SettingsDialogContainer {

    public final ScrollView base;
    public final Button theme;
    public final Button iconSize;
    public final Button thumbnails;
    public final Button sortBy;
    public final Button sortDirection;
    public final Button hidden;
    public final Button clearCache;
    public final Button close;

    public SettingsDialogContainer(Activity activity) {
        final int pad = Ui.dp(activity, 16);
        final int gap = Ui.dp(activity, 4);
        final int headerTop = Ui.dp(activity, 12);

        final LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(pad, pad, pad, pad);
        content.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        addHeader(activity, content, "Appearance", 0);
        theme = addRow(activity, content, gap);
        iconSize = addRow(activity, content, gap);
        thumbnails = addRow(activity, content, gap);

        addHeader(activity, content, "Browsing", headerTop);
        sortBy = addRow(activity, content, gap);
        sortDirection = addRow(activity, content, gap);
        hidden = addRow(activity, content, gap);

        addHeader(activity, content, "Storage", headerTop);
        clearCache = addRow(activity, content, gap);
        clearCache.setText("Clear thumbnail cache");

        close = new Button(activity);
        close.setText("Done");
        close.setTextSize(15);
        Ui.applyPrimary(close);
        final LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(activity, 44));
        closeParams.topMargin = Ui.dp(activity, 16);
        close.setLayoutParams(closeParams);
        content.addView(close);

        base = new ScrollView(activity);
        base.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        base.addView(content);
    }

    private static void addHeader(Activity activity, LinearLayout parent, String title, int topMargin) {
        final TextView header = new TextView(activity);
        header.setText(title);
        header.setTextSize(12);
        header.setTextColor(Ui.color(activity, R.attr.textMuted));
        final int padH = Ui.dp(activity, 4);
        header.setPadding(padH, 0, padH, 0);
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = topMargin;
        params.bottomMargin = Ui.dp(activity, 2);
        header.setLayoutParams(params);
        parent.addView(header);
    }

    private static Button addRow(Activity activity, LinearLayout parent, int gap) {
        final Button button = new Button(activity);
        button.setTextSize(14);
        button.setAllCaps(false);
        button.setTextColor(Ui.color(activity, R.attr.foreground));
        button.setBackgroundResource(Ui.drawableRes(activity, R.attr.ghostBackground));
        button.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        final int padH = Ui.dp(activity, 12);
        button.setPadding(padH, 0, padH, 0);
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(activity, 44));
        params.topMargin = gap;
        button.setLayoutParams(params);
        parent.addView(button);
        return button;
    }
}
