package com.martinmimigames.simplefileexplorer;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import com.martinmimigames.simplefileexplorer.view.ItemView;
import mg.utils.helper.MainThread;

import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Binds thumbnails only for rows near the viewport and releases them once
 * they scroll out of range, keeping memory bounded with the non-recycling
 * list layout.
 */
final class ThumbnailCoordinator {

    private final Activity activity;
    private final ScrollView scrollView;
    private final LinearLayout listView;
    private final ThumbnailLoader loader;
    private final AppState state;
    private final ArrayList<ItemView> items = new ArrayList<>();
    private final AtomicBoolean passScheduled = new AtomicBoolean(false);

    ThumbnailCoordinator(Activity activity, ScrollView scrollView, LinearLayout listView,
                         ThumbnailLoader loader, AppState state) {
        this.activity = activity;
        this.scrollView = scrollView;
        this.listView = listView;
        this.loader = loader;
        this.state = state;
    }

    void add(ItemView item) {
        synchronized (items) {
            items.add(item);
        }
    }

    void clear() {
        final ItemView[] snapshot;
        synchronized (items) {
            snapshot = items.toArray(new ItemView[0]);
            items.clear();
        }
        for (ItemView item : snapshot) item.unbindThumbnail();
    }

    void schedule() {
        if (!passScheduled.compareAndSet(false, true)) return;
        MainThread.runDelayed(() -> {
            passScheduled.set(false);
            updateVisible();
        }, 60);
    }

    private void updateVisible() {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        final int height = scrollView.getHeight();
        if (height <= 0) return;
        final ItemView[] snapshot;
        synchronized (items) {
            if (items.isEmpty()) return;
            snapshot = items.toArray(new ItemView[0]);
        }
        final int scrollY = scrollView.getScrollY();
        final int margin = height / 2;
        final int top = scrollY - margin;
        final int bottom = scrollY + height + margin;
        final int targetPx = Ui.dp(activity, ItemSize.iconDp(state.iconSize));
        for (ItemView item : snapshot) {
            if (item.getParent() != listView) continue;
            if (item.getVisibility() != View.VISIBLE) {
                item.unbindThumbnail();
                continue;
            }
            if (item.getBottom() >= top && item.getTop() <= bottom) {
                item.bindThumbnail(loader, targetPx);
            } else {
                item.unbindThumbnail();
            }
        }
    }
}
