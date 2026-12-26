package com.martinmimigames.simplefileexplorer.layout;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.martinmimigames.simplefileexplorer.FileOperation;
import com.martinmimigames.simplefileexplorer.R;
import com.martinmimigames.simplefileexplorer.Ui;
import com.martinmimigames.simplefileexplorer.ZipOperation;

import java.util.List;

/**
 * Read-only browser for the entries of a ZIP archive. Shows names and sizes
 * without extracting anything and offers extracting the whole archive.
 */
public final class ZipContentsDialogContainer {

    private static final int MAX_ROWS = 500;

    public final LinearLayout base;
    public final TextView summary;
    public final Button extractAll;
    public final Button close;

    public ZipContentsDialogContainer(Activity activity, String archiveName,
                                      List<ZipOperation.EntryInfo> entries) {
        final int pad = Ui.dp(activity, 16);
        final int gap = Ui.dp(activity, 4);

        base = new LinearLayout(activity);
        base.setOrientation(LinearLayout.VERTICAL);
        base.setPadding(pad, pad, pad, pad);
        base.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        int fileCount = 0;
        int dirCount = 0;
        long totalSize = 0L;
        for (ZipOperation.EntryInfo entry : entries) {
            if (entry.directory) dirCount++;
            else fileCount++;
            totalSize += entry.size;
        }

        summary = new TextView(activity);
        summary.setText(fileCount + (fileCount == 1 ? " file · " : " files · ")
                + dirCount + (dirCount == 1 ? " folder · " : " folders · ")
                + FileOperation.getReadableMemorySize(totalSize));
        summary.setTextSize(12);
        summary.setTextColor(Ui.color(activity, R.attr.textMuted));
        final LinearLayout.LayoutParams summaryParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        summaryParams.bottomMargin = Ui.dp(activity, 8);
        summary.setLayoutParams(summaryParams);
        base.addView(summary);

        final LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        final int shown = Math.min(entries.size(), MAX_ROWS);
        for (int i = 0; i < shown; i++) {
            list.addView(createRow(activity, entries.get(i)));
        }
        if (entries.size() > shown) {
            final TextView more = new TextView(activity);
            more.setText("… and " + (entries.size() - shown) + " more entries");
            more.setTextSize(12);
            more.setTextColor(Ui.color(activity, R.attr.textMuted));
            final int padV = Ui.dp(activity, 6);
            more.setPadding(0, padV, 0, padV);
            list.addView(more);
        }
        if (entries.isEmpty()) {
            final TextView empty = new TextView(activity);
            empty.setText("This archive is empty");
            empty.setTextSize(14);
            empty.setTextColor(Ui.color(activity, R.attr.textSecondary));
            final int padV = Ui.dp(activity, 16);
            empty.setPadding(0, padV, 0, padV);
            list.addView(empty);
        }

        final ScrollView scroll = new ScrollView(activity);
        final int screenHeight = activity.getResources().getDisplayMetrics().heightPixels;
        final int maxListHeight = (int) (screenHeight * 0.55f);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, maxListHeight));
        scroll.setVerticalScrollBarEnabled(true);
        scroll.addView(list);
        base.addView(scroll);

        final Button extractAllButton = new Button(activity);
        extractAllButton.setText("Extract all");
        extractAllButton.setTextSize(15);
        extractAllButton.setAllCaps(false);
        Ui.applyPrimary(extractAllButton);
        final LinearLayout.LayoutParams extractParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(activity, 44));
        extractParams.topMargin = Ui.dp(activity, 12);
        extractAllButton.setLayoutParams(extractParams);
        extractAllButton.setEnabled(fileCount > 0);
        base.addView(extractAllButton);
        extractAll = extractAllButton;

        final Button closeButton = new Button(activity);
        closeButton.setText("Close");
        closeButton.setTextSize(15);
        closeButton.setAllCaps(false);
        closeButton.setTextColor(Ui.color(activity, R.attr.textSecondary));
        closeButton.setBackgroundResource(Ui.drawableRes(activity, R.attr.ghostBackground));
        closeButton.setGravity(Gravity.CENTER);
        final LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(activity, 44));
        closeParams.topMargin = gap;
        closeButton.setLayoutParams(closeParams);
        base.addView(closeButton);
        close = closeButton;
    }

    private static LinearLayout createRow(Activity activity, ZipOperation.EntryInfo entry) {
        final LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final int padV = Ui.dp(activity, 5);
        row.setPadding(0, padV, 0, padV);

        final TextView name = new TextView(activity);
        name.setText(entry.directory ? entry.name : entry.name);
        name.setTextSize(13);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        name.setTextColor(Ui.color(activity, entry.directory
                ? R.attr.textSecondary : R.attr.foreground));
        if (entry.directory) name.setTypeface(Typeface.DEFAULT_BOLD);
        final LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        name.setLayoutParams(nameParams);
        row.addView(name);

        final TextView size = new TextView(activity);
        size.setText(entry.directory ? "" : FileOperation.getReadableMemorySize(entry.size));
        size.setTextSize(12);
        size.setTextColor(Ui.color(activity, R.attr.textMuted));
        size.setTypeface(Typeface.MONOSPACE);
        final LinearLayout.LayoutParams sizeParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sizeParams.leftMargin = Ui.dp(activity, 8);
        size.setLayoutParams(sizeParams);
        row.addView(size);

        return row;
    }
}
