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

    public final Button delete;

    public final Button cancel;

    public DeleteConfirmationDialogContainer(Activity activity) {
        final int pad = Ui.dp(activity, 20);
        final int gap = Ui.dp(activity, 4);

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

        delete = new Button(activity);
        delete.setText("Delete");
        delete.setTextSize(15);
        delete.setTextColor(Ui.color(activity, R.attr.danger));
        final LinearLayout.LayoutParams deleteParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        deleteParams.topMargin = gap;
        delete.setLayoutParams(deleteParams);
        base.addView(delete);

        cancel = new Button(activity);
        cancel.setText("Cancel");
        cancel.setTextSize(15);
        cancel.setTextColor(Ui.color(activity, R.attr.textSecondary));
        final LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        cancelParams.topMargin = gap;
        cancel.setLayoutParams(cancelParams);
        base.addView(cancel);
    }
}
