package com.martinmimigames.simplefileexplorer.layout;

import android.app.Activity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.martinmimigames.simplefileexplorer.R;
import com.martinmimigames.simplefileexplorer.Ui;

public class DeleteConfirmationDialogContainer {

    public final LinearLayout base;

    public final TextView deleteList;

    /** Yes button, placed on the right. */
    public final Button delete;

    /** No button, placed on the left. */
    public final Button cancel;

    public DeleteConfirmationDialogContainer(Activity activity) {
        final int pad = Ui.dp(activity, 20);
        final int gap = Ui.dp(activity, 8);

        base = new LinearLayout(activity);
        base.setOrientation(LinearLayout.VERTICAL);
        base.setPadding(pad, pad, pad, pad);
        base.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        deleteList = new TextView(activity);
        deleteList.setTextSize(15);
        deleteList.setTextColor(Ui.color(activity, R.attr.textSecondary));
        deleteList.setLineSpacing(Ui.dp(activity, 4), 1f);
        deleteList.setPadding(0, 0, 0, Ui.dp(activity, 8));

        final ScrollView scrollView = new ScrollView(activity);
        scrollView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        scrollView.addView(deleteList, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        base.addView(scrollView);

        final LinearLayout buttonRow = new LinearLayout(activity);
        buttonRow.setOrientation(LinearLayout.HORIZONTAL);
        final LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rowParams.topMargin = Ui.dp(activity, 8);
        buttonRow.setLayoutParams(rowParams);

        cancel = new Button(activity);
        cancel.setText("No");
        cancel.setTextSize(15);
        cancel.setTextColor(Ui.color(activity, R.attr.textSecondary));
        cancel.setBackgroundResource(Ui.drawableRes(activity, R.attr.ghostBackground));
        final LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
                0, Ui.dp(activity, 44), 1f);
        cancelParams.rightMargin = gap / 2;
        cancel.setLayoutParams(cancelParams);
        buttonRow.addView(cancel);

        delete = new Button(activity);
        delete.setText("Yes");
        delete.setTextSize(15);
        delete.setTextColor(Ui.color(activity, R.attr.danger));
        delete.setBackgroundResource(Ui.drawableRes(activity, R.attr.ghostBackground));
        final LinearLayout.LayoutParams deleteParams = new LinearLayout.LayoutParams(
                0, Ui.dp(activity, 44), 1f);
        deleteParams.leftMargin = gap / 2;
        delete.setLayoutParams(deleteParams);
        buttonRow.addView(delete);

        base.addView(buttonRow);
    }
}
