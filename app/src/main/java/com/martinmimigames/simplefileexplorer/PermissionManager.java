package com.martinmimigames.simplefileexplorer;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import static android.provider.Settings.*;

public class PermissionManager {

    private static final int textId = Integer.MAX_VALUE - 1;
    private static final int cancelId = Integer.MAX_VALUE - 2;
    private static final int grantId = Integer.MAX_VALUE - 3;
    private final Activity activity;
    private final Dialog permissionDialog;

    public PermissionManager(Activity activity, int dialogTheme) {

        this.activity = activity;

        final int pad = Ui.dp(activity, 20);
        final int gap = Ui.dp(activity, 4);

        permissionDialog = new Dialog(this.activity, dialogTheme);
        permissionDialog.setCancelable(false);
        permissionDialog.setTitle("Permission request");

        final LinearLayout layout = new LinearLayout(this.activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(pad, pad, pad, pad);
        layout.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        final TextView text = new TextView(this.activity);
        text.setId(textId);
        text.setTextSize(15);
        text.setTextColor(Ui.color(this.activity, R.attr.textSecondary));
        text.setLineSpacing(Ui.dp(this.activity, 4), 1f);
        text.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        layout.addView(text);

        final LinearLayout buttonRow = new LinearLayout(this.activity);
        buttonRow.setOrientation(LinearLayout.HORIZONTAL);
        final LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rowParams.topMargin = Ui.dp(this.activity, 16);
        buttonRow.setLayoutParams(rowParams);

        final Button deny = new Button(this.activity);
        deny.setId(cancelId);
        deny.setText("Deny");
        deny.setTextSize(15);
        deny.setTextColor(Ui.color(this.activity, R.attr.textSecondary));
        final LinearLayout.LayoutParams denyParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        denyParams.rightMargin = gap;
        deny.setLayoutParams(denyParams);
        deny.setOnClickListener((v) -> permissionDialog.dismiss());
        buttonRow.addView(deny);

        final Button grant = new Button(this.activity);
        grant.setId(grantId);
        grant.setText("Grant");
        grant.setTextSize(15);
        Ui.applyPrimary(grant);
        final LinearLayout.LayoutParams grantParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        grantParams.leftMargin = gap;
        grant.setLayoutParams(grantParams);
        buttonRow.addView(grant);

        layout.addView(buttonRow);
        permissionDialog.setContentView(layout);
    }

    public boolean havePermission(String permission) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        boolean permissionAllowed = activity.getPackageManager().checkPermission(permission, activity.getPackageName()) == PackageManager.PERMISSION_GRANTED;
        if (!permissionAllowed) {
            switch (permission) {
                case Manifest.permission.READ_EXTERNAL_STORAGE:
                case Manifest.permission.WRITE_EXTERNAL_STORAGE:
                    if (Build.VERSION.SDK_INT >= 30)
                        permissionAllowed = Environment.isExternalStorageManager();
                    break;
            }
        }
        return permissionAllowed;
    }

    public boolean havePermission(String[] permissions) {
        for (String permission : permissions)
            if (!havePermission(permission))
                return false;
        return true;
    }

    @SuppressLint("SetTextI18n")
    public boolean getPermission(String permission, String description, boolean cancelable) {
        if (havePermission(permission))
            return true;

        activity.runOnUiThread(() -> {
            if (activity.isFinishing() || permissionDialog.isShowing()) return;

            ((TextView) permissionDialog.findViewById(textId)).setText(description);
            permissionDialog.findViewById(cancelId).setVisibility(cancelable ? View.VISIBLE : View.GONE);
            permissionDialog.findViewById(grantId).setOnClickListener((v) -> {
                permissionDialog.dismiss();
                openSettings(permission);
            });

            try {
                permissionDialog.show();
            } catch (RuntimeException ignored) {
                // activity window is not ready or the activity is already gone
            }
        });
        return false;
    }

    public void dismiss() {
        activity.runOnUiThread(() -> {
            try {
                if (permissionDialog.isShowing()) permissionDialog.dismiss();
            } catch (RuntimeException ignored) {
            }
        });
    }

    public void openSettings(String permission) {
        switch (permission) {
            case Manifest.permission.WRITE_EXTERNAL_STORAGE:
            case Manifest.permission.READ_EXTERNAL_STORAGE:
                if (Build.VERSION.SDK_INT >= 30) {
                    try {
                        final Intent intent = new Intent(ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        final Uri uri = Uri.fromParts("package", activity.getPackageName(), null);
                        intent.setData(uri);
                        activity.startActivity(intent);
                        return;
                    } catch (ActivityNotFoundException ignored) {
                    }
                }
                break;
        }
        try {
            final Intent intent = new Intent(ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            final Uri uri = Uri.fromParts("package", activity.getPackageName(), null);
            intent.setData(uri);
            activity.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            try {
                final Intent intent = new Intent(ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(intent);
            } catch (ActivityNotFoundException ignored) {
            }
        }
    }
}
