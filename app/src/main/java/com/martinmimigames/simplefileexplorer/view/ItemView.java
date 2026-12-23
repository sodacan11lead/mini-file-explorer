package com.martinmimigames.simplefileexplorer.view;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.martinmimigames.simplefileexplorer.R;
import com.martinmimigames.simplefileexplorer.Ui;
import mg.utils.helper.MainThread;

import java.io.File;

@SuppressLint("ViewConstructor")
public class ItemView extends LinearLayout {
    public final File file;
    private final View indicator;

    public ItemView(Context context, ViewGroup viewGroup, int iconRes, int iconColorAttr,
                    final File file, OnClickListener onClickListener,
                    OnLongClickListener onLongClickListener) {
        super(context);

        this.file = file;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setClickable(true);
        setMinimumHeight(Ui.dp(context, 52));
        final LayoutParams layoutParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        final int rowGap = Ui.dp(context, 2);
        layoutParams.setMargins(0, rowGap, 0, rowGap);
        setLayoutParams(layoutParams);
        setOnClickListener(onClickListener);
        setOnLongClickListener(onLongClickListener);

        LayoutInflater.from(context).inflate(R.layout.item_file, this, true);
        indicator = findViewById(R.id.item_indicator);

        final ImageView icon = findViewById(R.id.item_icon);
        icon.setImageResource(iconRes);
        final TextView name = findViewById(R.id.item_name);
        name.setText(file.getName());

        MainThread.run(() -> {
            icon.setColorFilter(Ui.color(context, iconColorAttr), PorterDuff.Mode.SRC_IN);
            viewGroup.addView(this);
        });
    }

    /**
     * Highlights the row when it is part of the current selection. The amber
     * tab at the left edge is the only accent used in the file list.
     */
    public void setActive(boolean active) {
        if (active) {
            indicator.setBackgroundColor(Ui.color(getContext(), R.attr.accent));
            setBackgroundResource(Ui.drawableRes(getContext(), R.attr.rowSelectedBackground));
        } else {
            indicator.setBackgroundColor(Color.TRANSPARENT);
            setBackgroundColor(Color.TRANSPARENT);
        }
        setSelected(active);
    }
}
