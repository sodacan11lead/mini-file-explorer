package com.martinmimigames.simplefileexplorer;

import android.app.Activity;
import android.app.Dialog;
import android.os.Build;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import com.martinmimigames.simplefileexplorer.layout.ZipContentsDialogContainer;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/**
 * Handles ZIP dialogs for the classic main branch: creating archives,
 * extracting them and browsing the entries of an archive without extracting.
 * Background work runs in {@link ZipTaskService} when possible.
 */
final class ZipController {

    interface Host {
        Activity activity();
        AppState state();
        int dialogTheme();
        File[] selectedFiles();
        ExecutorService executor();
        void leaveSelectionMode();
        void startZipTask(String mode, String[] sources, String targetPath);
        void showToast(String message);
    }

    private final Host host;
    private final Activity activity;
    private final Dialog dialog;
    private final EditText nameInput;
    private Dialog contentsDialog;
    private ZipContentsDialogContainer contentsContainer;
    private int contentsRequestId;

    ZipController(Host host) {
        this.host = host;
        this.activity = host.activity();
        dialog = new Dialog(activity, host.dialogTheme());
        dialog.setTitle("Create ZIP");

        final int pad = Ui.dp(activity, 20);
        final int gap = Ui.dp(activity, 8);
        final LinearLayout base = new LinearLayout(activity);
        base.setOrientation(LinearLayout.VERTICAL);
        base.setPadding(pad, pad, pad, pad);
        base.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        nameInput = new EditText(activity);
        nameInput.setSingleLine(true);
        nameInput.setHint("Archive name");
        nameInput.setTextSize(16);
        nameInput.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        base.addView(nameInput);

        final LinearLayout buttons = new LinearLayout(activity);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        final LinearLayout.LayoutParams buttonsParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        buttonsParams.topMargin = gap;
        buttons.setLayoutParams(buttonsParams);

        final Button cancel = new Button(activity);
        cancel.setText("Cancel");
        cancel.setTextSize(15);
        cancel.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        cancel.setOnClickListener(v -> dialog.dismiss());
        buttons.addView(cancel);

        final Button create = new Button(activity);
        create.setText("Create");
        create.setTextSize(15);
        create.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        create.setOnClickListener(v -> createArchive());
        buttons.addView(create);

        base.addView(buttons);
        dialog.setContentView(base);
    }

    void dismiss() {
        try {
            if (dialog.isShowing()) dialog.dismiss();
        } catch (RuntimeException ignored) {
        }
        dismissContents();
    }

    private void dismissContents() {
        contentsRequestId++;
        try {
            if (contentsDialog != null && contentsDialog.isShowing()) contentsDialog.dismiss();
        } catch (RuntimeException ignored) {
        }
        contentsDialog = null;
        contentsContainer = null;
    }

    void openDialog() {
        final File[] selection = host.selectedFiles();
        if (selection.length == 0) return;
        String suggestion;
        if (selection.length == 1) {
            final File source = selection[0];
            String base = source.getName();
            if (source.isFile()) {
                final int dot = base.lastIndexOf('.');
                if (dot > 0) base = base.substring(0, dot);
            }
            if (base.length() == 0) base = "archive";
            suggestion = base + ".zip";
        } else {
            suggestion = "archive.zip";
        }
        nameInput.setText(suggestion);
        dialog.show();
    }

    private void createArchive() {
        final File[] selection = host.selectedFiles();
        if (selection.length == 0) {
            dialog.dismiss();
            return;
        }
        String name = nameInput.getText().toString().trim();
        if (name.length() == 0) {
            host.showToast("Enter an archive name");
            return;
        }
        if (!name.toLowerCase(Locale.ENGLISH).endsWith(".zip")) name = name + ".zip";
        if (!MainActivity.isValidFileName(name)) {
            host.showToast("Enter a valid name");
            return;
        }
        final String currentPath = host.state().filePath;
        if (currentPath == null) {
            host.showToast("Open a folder first");
            return;
        }
        final File target = new File(currentPath, name);
        if (target.exists()) {
            host.showToast("That name is already in use");
            return;
        }
        dialog.dismiss();
        host.leaveSelectionMode();
        final String[] paths = new String[selection.length];
        for (int i = 0; i < selection.length; i++) paths[i] = selection[i].getAbsolutePath();
        host.startZipTask(ZipTaskService.MODE_ZIP_CREATE, paths, target.getAbsolutePath());
    }

    void extract(final File zip) {
        final File parent = zip.getParentFile();
        if (parent == null) {
            host.showToast("Could not extract " + zip.getName());
            return;
        }
        final File destination = uniqueExtractDir(parent, zip);
        host.startZipTask(ZipTaskService.MODE_ZIP_EXTRACT,
                new String[]{zip.getAbsolutePath()}, destination.getAbsolutePath());
    }

    /**
     * Loads the entry list of {@code zip} off the main thread and then shows
     * the read-only contents browser.
     */
    void showContents(final File zip) {
        dismissContents();
        final int requestId = ++contentsRequestId;
        final ExecutorService executor = host.executor();
        executor.execute(() -> {
            if (Thread.currentThread().isInterrupted()) return;
            final List<ZipOperation.EntryInfo> entries = ZipOperation.listEntries(zip);
            activity.runOnUiThread(() -> {
                if (requestId != contentsRequestId || activity.isFinishing()) return;
                if (Build.VERSION.SDK_INT >= 17 && activity.isDestroyed()) return;
                if (entries == null) {
                    host.showToast("Could not read " + zip.getName());
                    return;
                }
                contentsDialog = new Dialog(activity, host.dialogTheme());
                contentsDialog.setTitle(zip.getName());
                contentsContainer = new ZipContentsDialogContainer(activity, zip.getName(), entries);
                contentsDialog.setContentView(contentsContainer.base);
                contentsContainer.close.setOnClickListener(v -> dismissContents());
                contentsContainer.extractAll.setOnClickListener(v -> {
                    dismissContents();
                    extract(zip);
                });
                contentsDialog.setOnCancelListener(d -> dismissContents());
                contentsDialog.show();
            });
        });
    }

    private static File uniqueExtractDir(final File parent, final File zip) {
        String base = zip.getName();
        if (base.toLowerCase(Locale.ENGLISH).endsWith(".zip")) {
            base = base.substring(0, base.length() - 4);
        }
        if (base.length() == 0) base = "extracted";
        File dir = new File(parent, base);
        int suffix = 1;
        while (dir.exists()) {
            dir = new File(parent, base + " (" + suffix + ")");
            suffix++;
        }
        return dir;
    }
}
