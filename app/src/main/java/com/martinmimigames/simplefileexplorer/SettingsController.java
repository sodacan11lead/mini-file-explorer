package com.martinmimigames.simplefileexplorer;

import android.app.Activity;
import android.app.Dialog;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Window;
import android.view.WindowManager;
import com.martinmimigames.simplefileexplorer.layout.SettingsDialogContainer;

/**
 * Owns the grouped settings dialog and applies preference changes for the
 * classic main branch (theme, hidden files and sorting).
 */
final class SettingsController {

    interface Host {
        Activity activity();
        AppState state();
        Preferences preferences();
        int dialogTheme();
        void applyThemeAndRecreate();
        void refreshFolder();
        void showToast(String message);
    }

    private final Host host;
    private final Dialog dialog;
    private final SettingsDialogContainer container;

    SettingsController(Host host) {
        this.host = host;
        final Activity activity = host.activity();
        dialog = new Dialog(activity, host.dialogTheme());
        dialog.setTitle("Settings");
        container = new SettingsDialogContainer(activity);
        dialog.setContentView(container.base);

        container.close.setOnClickListener(v -> dialog.dismiss());

        container.theme.setOnClickListener(v -> {
            final AppState state = host.state();
            state.theme = switch (state.theme) {
                case AppState.Theme.LIGHT_THEME -> AppState.Theme.DARK_THEME;
                case AppState.Theme.DARK_THEME -> AppState.Theme.AMOLED_THEME;
                case AppState.Theme.AMOLED_THEME ->
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.FROYO)
                                ? AppState.Theme.SYSTEM_THEME : AppState.Theme.LIGHT_THEME;
                default -> AppState.Theme.LIGHT_THEME;
            };
            saveInt(Preferences.THEME_KEY, state.theme);
            dialog.dismiss();
            host.applyThemeAndRecreate();
        });

        container.hidden.setOnClickListener(v -> {
            final AppState state = host.state();
            state.showHidden = !state.showHidden;
            host.preferences().getSharedPreferences().edit()
                    .putBoolean(Preferences.TOGGLE_HIDDEN_KEY, state.showHidden).commit();
            refreshLabels();
            host.refreshFolder();
        });

        container.sortBy.setOnClickListener(v -> {
            final AppState state = host.state();
            state.sorterName = switch (state.sorterName) {
                case AppState.Sorters.DESCENDING_CHARACTER_SORTER_TAG ->
                        AppState.Sorters.DESCENDING_MODIFIED_TIME_SORTER_TAG;
                case AppState.Sorters.DESCENDING_MODIFIED_TIME_SORTER_TAG ->
                        AppState.Sorters.DESCENDING_FILE_SIZE_TAG;
                default -> AppState.Sorters.DESCENDING_CHARACTER_SORTER_TAG;
            };
            host.preferences().getSharedPreferences().edit()
                    .putString(Preferences.SORTER_KEY, state.sorterName).commit();
            refreshLabels();
            host.refreshFolder();
        });

        container.sortDirection.setOnClickListener(v -> {
            final AppState state = host.state();
            state.sorterAscending = !state.sorterAscending;
            host.preferences().getSharedPreferences().edit()
                    .putBoolean(Preferences.SORTER_FLIP, state.sorterAscending).commit();
            refreshLabels();
            host.refreshFolder();
        });
    }

    void show() {
        refreshLabels();
        dialog.show();
        final Window window = dialog.getWindow();
        if (window == null) return;
        final Activity activity = host.activity();
        final DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        final int maxWidth = Ui.dp(activity, 560);
        final int width = Math.min((int) (metrics.widthPixels * 0.92f), maxWidth);
        window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
    }

    void dismiss() {
        try {
            if (dialog.isShowing()) dialog.dismiss();
        } catch (RuntimeException ignored) {
        }
    }

    private void saveInt(String key, int value) {
        host.preferences().getSharedPreferences().edit().putInt(key, value).commit();
    }

    private void refreshLabels() {
        final AppState state = host.state();
        container.theme.setText("Theme: " + switch (state.theme) {
            case AppState.Theme.LIGHT_THEME -> "Light";
            case AppState.Theme.SYSTEM_THEME -> "System";
            case AppState.Theme.AMOLED_THEME -> "AMOLED";
            default -> "Dark";
        });
        container.hidden.setText("Show hidden files: " + (state.showHidden ? "On" : "Off"));
        final String sortName = switch (state.sorterName) {
            case AppState.Sorters.DESCENDING_MODIFIED_TIME_SORTER_TAG -> "Modified";
            case AppState.Sorters.DESCENDING_FILE_SIZE_TAG -> "Size";
            default -> "Name";
        };
        container.sortBy.setText("Sort by: " + sortName);
        container.sortDirection.setText("Direction: " + (state.sorterAscending ? "Ascending" : "Descending"));
    }
}
