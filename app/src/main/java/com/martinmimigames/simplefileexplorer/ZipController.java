package com.martinmimigames.simplefileexplorer;

import android.app.Activity;
import android.app.Dialog;
import android.widget.EditText;
import mg.utils.notify.ToastHelper;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/**
 * Handles ZIP creation and extraction dialogs and background work.
 */
final class ZipController {

    interface Host {
        Activity activity();
        AppState state();
        int dialogTheme();
        File[] selectedFiles();
        ExecutorService executor();
        void leaveSelectionMode();
        void startOperation();
        void finishOperation();
        void refreshFolder();
        void showToast(String message);
    }

    private final Host host;
    private final Activity activity;
    private final Dialog dialog;

    ZipController(Host host) {
        this.host = host;
        this.activity = host.activity();
        dialog = new Dialog(activity, host.dialogTheme());
        dialog.setTitle("Create ZIP");
        dialog.setContentView(R.layout.zip_name);
        dialog.findViewById(R.id.zip_name_cancel).setOnClickListener(v -> dialog.dismiss());
        dialog.findViewById(R.id.zip_name_create).setOnClickListener(v -> createArchive());
    }

    void dismiss() {
        try {
            if (dialog.isShowing()) dialog.dismiss();
        } catch (RuntimeException ignored) {
        }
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
            if (base.isEmpty()) base = "archive";
            suggestion = base + ".zip";
        } else {
            suggestion = "archive.zip";
        }
        ((EditText) dialog.findViewById(R.id.zip_name_input)).setText(suggestion);
        dialog.show();
    }

    private void createArchive() {
        final File[] selection = host.selectedFiles();
        if (selection.length == 0) {
            dialog.dismiss();
            return;
        }
        String name = ((EditText) dialog.findViewById(R.id.zip_name_input)).getText().toString().trim();
        if (name.isEmpty()) {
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
        final String archiveName = name;
        final ExecutorService executor = host.executor();
        host.startOperation();
        executor.execute(() -> {
            boolean created = false;
            try {
                created = ZipOperation.create(selection, target);
            } finally {
                host.finishOperation();
            }
            final boolean success = created;
            activity.runOnUiThread(() -> {
                ToastHelper.showShort(activity.getApplicationContext(), success
                        ? "Created " + archiveName : "Could not create " + archiveName);
                if (!activity.isFinishing() && !activity.isDestroyed()) host.refreshFolder();
            });
        });
    }

    void extract(final File zip) {
        final File parent = zip.getParentFile();
        if (parent == null) {
            host.showToast("Could not extract " + zip.getName());
            return;
        }
        final File destination = uniqueExtractDir(parent, zip);
        final ExecutorService executor = host.executor();
        host.startOperation();
        executor.execute(() -> {
            boolean extracted = false;
            try {
                extracted = ZipOperation.extract(zip, destination);
            } finally {
                host.finishOperation();
            }
            final boolean success = extracted;
            activity.runOnUiThread(() -> {
                ToastHelper.showShort(activity.getApplicationContext(), success
                        ? "Extracted to " + destination.getName()
                        : "Could not extract " + zip.getName());
                if (!activity.isFinishing() && !activity.isDestroyed()) host.refreshFolder();
            });
        });
    }

    private static File uniqueExtractDir(final File parent, final File zip) {
        String base = zip.getName();
        if (base.toLowerCase(Locale.ENGLISH).endsWith(".zip")) {
            base = base.substring(0, base.length() - 4);
        }
        if (base.isEmpty()) base = "extracted";
        File dir = new File(parent, base);
        int suffix = 1;
        while (dir.exists()) {
            dir = new File(parent, base + " (" + suffix + ")");
            suffix++;
        }
        return dir;
    }
}
