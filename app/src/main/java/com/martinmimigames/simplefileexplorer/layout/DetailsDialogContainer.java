package com.martinmimigames.simplefileexplorer.layout;

import android.app.Activity;
import android.graphics.Typeface;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.martinmimigames.simplefileexplorer.R;
import com.martinmimigames.simplefileexplorer.Ui;

public final class DetailsDialogContainer {

    public final LinearLayout base;

    public final TextView size;

    public final TextView lastModified;

    public final TextView mime;

    public final TextView md5;

    public final Button copyMd5;

    public final Button checkMd5;

    public DetailsDialogContainer(Activity activity) {
        final int pad = Ui.dp(activity, 20);
        final int gap = Ui.dp(activity, 12);

        base = new LinearLayout(activity);
        base.setOrientation(LinearLayout.VERTICAL);
        base.setPadding(pad, pad, pad, pad);
        base.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        size = addField(activity, base, "Size", false, gap);
        lastModified = addField(activity, base, "Modified", false, gap);
        mime = addField(activity, base, "MIME", false, gap);
        md5 = addField(activity, base, "MD5", true, gap);

        final LinearLayout buttonContainer = new LinearLayout(activity);
        buttonContainer.setOrientation(LinearLayout.HORIZONTAL);
        buttonContainer.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        final int halfGap = Ui.dp(activity, 4);
        copyMd5 = new Button(activity);
        copyMd5.setText("Copy");
        copyMd5.setTextSize(14);
        final LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        copyParams.rightMargin = halfGap;
        copyMd5.setLayoutParams(copyParams);

        checkMd5 = new Button(activity);
        checkMd5.setText("Check");
        checkMd5.setTextSize(14);
        final LinearLayout.LayoutParams checkParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        checkParams.leftMargin = halfGap;
        checkMd5.setLayoutParams(checkParams);

        buttonContainer.addView(copyMd5);
        buttonContainer.addView(checkMd5);
        base.addView(buttonContainer);
    }

    private static TextView addField(Activity activity, LinearLayout parent, String label,
                                     boolean mono, int gap) {
        final LinearLayout field = new LinearLayout(activity);
        field.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout.LayoutParams fieldParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        fieldParams.bottomMargin = gap;
        field.setLayoutParams(fieldParams);

        final TextView labelView = new TextView(activity);
        labelView.setText(label);
        labelView.setTextSize(12);
        labelView.setTextColor(Ui.color(activity, R.attr.textMuted));
        labelView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        field.addView(labelView);

        final TextView value = new TextView(activity);
        value.setTextSize(mono ? 13 : 15);
        value.setTextColor(Ui.color(activity, R.attr.foreground));
        if (mono) value.setTypeface(Typeface.MONOSPACE);
        value.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        field.addView(value);

        parent.addView(field);
        return value;
    }
}
