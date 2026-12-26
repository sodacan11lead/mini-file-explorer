package com.martinmimigames.simplefileexplorer.view;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PorterDuff;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.martinmimigames.simplefileexplorer.ItemSize;
import com.martinmimigames.simplefileexplorer.R;
import com.martinmimigames.simplefileexplorer.ThumbnailLoader;
import com.martinmimigames.simplefileexplorer.Ui;
import mg.utils.helper.MainThread;

import java.io.File;
import java.util.concurrent.Future;

@SuppressLint("ViewConstructor")
public class ItemView extends LinearLayout {
    public final File file;
    private final View indicator;
    private final ImageView icon;
    private final int fallbackIconRes;
    private final int fallbackColorAttr;
    private final int iconPadding;
    private final boolean thumbnailCapable;
    private boolean thumbnailBound;
    private boolean thumbnailFailed;
    private Future<?> thumbnailTask;

    public ItemView(Context context, ViewGroup viewGroup, int iconRes, int iconColorAttr,
                    final File file, boolean thumbnailCapable, int sizePreset,
                    OnClickListener onClickListener, OnLongClickListener onLongClickListener) {
        super(context);

        this.file = file;
        this.fallbackIconRes = iconRes;
        this.fallbackColorAttr = iconColorAttr;
        this.thumbnailCapable = thumbnailCapable;
        final int iconSizePx = Ui.dp(context, ItemSize.iconDp(sizePreset));
        this.iconPadding = Ui.dp(context, ItemSize.paddingDp(sizePreset));
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setClickable(true);
        setMinimumHeight(Ui.dp(context, ItemSize.rowMinHeightDp(sizePreset)));
        final LayoutParams layoutParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        final int rowGap = Ui.dp(context, 2);
        layoutParams.setMargins(0, rowGap, 0, rowGap);
        setLayoutParams(layoutParams);
        setOnClickListener(onClickListener);
        setOnLongClickListener(onLongClickListener);

        LayoutInflater.from(context).inflate(R.layout.item_file, this, true);
        indicator = findViewById(R.id.item_indicator);
        final ViewGroup.LayoutParams indicatorParams = indicator.getLayoutParams();
        indicatorParams.height = Ui.dp(context, ItemSize.indicatorHeightDp(sizePreset));
        indicator.setLayoutParams(indicatorParams);

        icon = findViewById(R.id.item_icon);
        final ViewGroup.LayoutParams iconParams = icon.getLayoutParams();
        iconParams.width = iconSizePx;
        iconParams.height = iconSizePx;
        icon.setLayoutParams(iconParams);
        icon.setPadding(iconPadding, iconPadding, iconPadding, iconPadding);
        icon.setImageResource(iconRes);
        if (thumbnailCapable && Build.VERSION.SDK_INT >= 21) {
            icon.setClipToOutline(true);
            final float radius = Ui.dp(context, ItemSize.cornerRadiusDp(sizePreset));
            icon.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                }
            });
        }
        final TextView name = findViewById(R.id.item_name);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, ItemSize.textSp(sizePreset));
        name.setText(file.getName());

        MainThread.run(() -> {
            icon.setColorFilter(Ui.color(context, iconColorAttr), PorterDuff.Mode.SRC_IN);
            viewGroup.addView(this);
        });
    }

    /**
     * Starts loading the thumbnail for this row if it is not already loaded.
     * Must be called on the main thread.
     */
    public void bindThumbnail(final ThumbnailLoader loader, final int targetPx) {
        if (!thumbnailCapable || thumbnailBound || thumbnailFailed) return;
        thumbnailBound = true;
        final Object requestTag = new Object();
        icon.setTag(requestTag);
        thumbnailTask = loader.load(file, targetPx, bitmap -> {
            if (icon.getTag() != requestTag) return;
            thumbnailTask = null;
            if (bitmap != null) {
                icon.clearColorFilter();
                icon.setPadding(0, 0, 0, 0);
                icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
                icon.setImageBitmap(bitmap);
            } else {
                thumbnailFailed = true;
                showFallbackIcon();
            }
        });
    }

    /**
     * Releases the thumbnail of this row (fallback icon is shown again) so
     * off-screen bitmaps can be garbage collected. Main thread only.
     */
    public void unbindThumbnail() {
        if (!thumbnailCapable || !thumbnailBound) return;
        thumbnailBound = false;
        icon.setTag(null);
        final Future<?> task = thumbnailTask;
        thumbnailTask = null;
        if (task != null) task.cancel(true);
        thumbnailFailed = false;
        showFallbackIcon();
    }

    private void showFallbackIcon() {
        icon.setImageResource(fallbackIconRes);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setPadding(iconPadding, iconPadding, iconPadding, iconPadding);
        icon.setColorFilter(Ui.color(getContext(), fallbackColorAttr), PorterDuff.Mode.SRC_IN);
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
