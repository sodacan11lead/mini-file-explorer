package com.martinmimigames.simplefileexplorer;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.Dialog;
import android.content.ComponentCallbacks2;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Looper;
import android.os.StatFs;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.martinmimigames.simplefileexplorer.layout.DeleteConfirmationDialogContainer;
import com.martinmimigames.simplefileexplorer.layout.DetailsDialogContainer;
import com.martinmimigames.simplefileexplorer.layout.OpenListDialogContainer;
import com.martinmimigames.simplefileexplorer.layout.SettingsDialogContainer;
import com.martinmimigames.simplefileexplorer.view.ItemView;
import mg.utils.clipboard.v1.ClipBoard;
import mg.utils.helper.MainThread;
import mg.utils.notify.ToastHelper;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static android.Manifest.permission.READ_EXTERNAL_STORAGE;
import static android.Manifest.permission.WRITE_EXTERNAL_STORAGE;

public class MainActivity extends Activity {
    private static final int ONGOING_OPERATION_ID = Integer.MAX_VALUE;
    private static final int LOADING_VIEW_ID = Integer.MAX_VALUE - 1;
    private final ShortTabOnButton shortTabOnButton;
    private final LongPressOnButton longPressOnButton;
    private final ArrayList<File> currentSelectedFiles;
    private final ExecutorService executor;
    private final FileOpener fopen;
    private final AppState currentState;

    private volatile boolean destroyed;
    private boolean allowHiddenFileDisplay;
    private final AtomicInteger operationCount = new AtomicInteger(0);
    private int detailsRequestId;
    private LinearLayout mainListView;
    private ScrollView listScrollView;
    private ThumbnailLoader thumbnailLoader;
    private final ArrayList<ItemView> thumbnailItems = new ArrayList<>();
    private final AtomicBoolean thumbnailPassScheduled = new AtomicBoolean(false);
    private boolean isCutElseCopy;
    private PermissionManager permissionManager;
    private Dialog openListDialog;
    private Dialog deleteConfirmationDialog;
    private DeleteConfirmationDialogContainer deleteConfirmationDialogContainer;
    private Dialog createDirectoryDialog;
    private Dialog renameDialog;
    private Dialog detailsDialog;
    private Dialog zipDialog;
    private Dialog settingsDialog;
    private SettingsDialogContainer settingsContainer;
    private OpenListDialogContainer openListDialogContainer;
    private final Preferences preferences;
    private ConcurrentManager concurrentManager;

    public MainActivity() {
        concurrentManager = new ConcurrentManager();
        shortTabOnButton = new ShortTabOnButton();
        longPressOnButton = new LongPressOnButton();
        currentSelectedFiles = new ArrayList<>(3);
        executor = Executors.newCachedThreadPool();
        fopen = new FileOpener(this);
        currentState = new AppState();

        preferences = new Preferences();
    }

    // For easier concurrent processes cancelling
    // no need for custom implementation
    private static final class ConcurrentManager {
        FutureTask<Boolean> listFiles;
        FutureTask<Void> listFilesAwaitTermination;
        Future<?> md5Calculator;
    }

    private void setupUI() {
        setupTopBar();
        setupSettingsDialog();
        setupMenu();
        setupSelectMenu();
        setupSingleSelectMenu();
        setupPasteMenu();
        setupOpenListDialogue();
        setupRenameDialog();
        setupDeleteDialog();
        setupCreateDirectoryDialog();
        setupZipDialog();
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (savedInstanceState != null) {
            currentState.filePath = savedInstanceState.getString(Preferences.FILE_PATH_KEY);
        }

        preferences.onCreate(this);

        var save = preferences.getSharedPreferences();
        allowHiddenFileDisplay = save.getBoolean(Preferences.TOGGLE_HIDDEN_KEY, false);
        currentState.sorterName = save.getString(Preferences.SORTER_KEY, AppState.Sorters.DESCENDING_MODIFIED_TIME_SORTER_TAG);
        currentState.sorterAscending = save.getBoolean(Preferences.SORTER_FLIP, false);
        currentState.theme = save.getInt(Preferences.THEME_KEY, AppState.Theme.AMOLED_THEME);
        currentState.iconSize = ItemSize.clamp(save.getInt(Preferences.ICON_SIZE_KEY, ItemSize.DEFAULT));
        currentState.thumbnailsEnabled = save.getBoolean(Preferences.THUMBNAILS_KEY, true);

        setTheme(getCurrentTheme());

        setContentView(R.layout.activity_main);

        permissionManager = new PermissionManager(this, getCurrentDialogTheme());

        final Intent intent = getIntent();
        final String action = intent == null ? null : intent.getAction();
        if (Intent.ACTION_OPEN_DOCUMENT.equals(action) || Intent.ACTION_GET_CONTENT.equals(action)) {
            fopen.isRequestDocument = true;
            setResult(RESULT_CANCELED);
        } else {
            fopen.isRequestDocument = false;
        }

        mainListView = findViewById(R.id.list);
        listScrollView = findViewById(R.id.list_scroll);
        thumbnailLoader = ThumbnailLoader.get(this);
        listScrollView.getViewTreeObserver().addOnScrollChangedListener(
                this::scheduleVisibleThumbnails);

        setupUI();

        // default app state is idle state
        currentState.changeTo(AppState.Mode.IDLE);
    }

    private int resolveTheme() {
        int theme = currentState.theme;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.FROYO && theme == AppState.Theme.SYSTEM_THEME) {
            theme = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        }
        return theme;
    }

    private int getCurrentTheme() {
        return switch (resolveTheme()) {
            case AppState.Theme.LIGHT_THEME -> R.style.app_theme_light;
            case AppState.Theme.AMOLED_THEME -> R.style.app_theme_amoled;
            default -> R.style.app_theme_default;
        };
    }

    private int getCurrentDialogTheme() {
        return switch (resolveTheme()) {
            case AppState.Theme.LIGHT_THEME -> R.style.app_theme_dialog_light;
            case AppState.Theme.AMOLED_THEME -> R.style.app_theme_dialog_amoled;
            default -> R.style.app_theme_dialog;
        };
    }

    private String getFolderTitle(final File folder) {
        final File primary = Environment.getExternalStorageDirectory();
        if (primary != null && primary.getAbsolutePath().equals(folder.getAbsolutePath()))
            return "Internal storage";
        final File parent = folder.getParentFile();
        if (parent != null && "/storage".equals(parent.getAbsolutePath())
                && !"emulated".equals(folder.getName()))
            return "SD card";
        final String name = folder.getName();
        return (name == null || name.isEmpty()) ? folder.getAbsolutePath() : name;
    }

    private String getSortByLabel() {
        final String name = switch (currentState.sorterName) {
            case AppState.Sorters.DESCENDING_MODIFIED_TIME_SORTER_TAG -> "Modified";
            case AppState.Sorters.DESCENDING_FILE_SIZE_SORTER_TAG -> "Size";
            default -> "Name";
        };
        return "Sort by: " + name;
    }

    private String getSortDirectionLabel() {
        return "Direction: " + (currentState.sorterAscending ? "Ascending" : "Descending");
    }

    private static String getHiddenLabel(final boolean shown) {
        return "Show hidden files: " + (shown ? "On" : "Off");
    }

    private String getIconSizeLabel() {
        return "Icon size: " + ItemSize.label(currentState.iconSize);
    }

    @Override
    public void onSaveInstanceState(Bundle savedInstanceState) {
        super.onSaveInstanceState(savedInstanceState);
        savedInstanceState.putString(Preferences.FILE_PATH_KEY, currentState.filePath);
    }

    @Override
    protected void onStart() {
        super.onStart();

        // Post to the list view so the activity window is ready before any
        // permission dialog is shown, and so all UI state is touched on the
        // main thread.
        mainListView.post(() -> {
            if (isFinishing() || destroyed) return;

            File folder = null;
            if (currentState.filePath != null) {
                final File saved = new File(currentState.filePath);
                if (saved.exists()) folder = saved;
            }
            if (folder == null) {
                final File[] storages = FileOperation.getAllStorages(this);
                if (storages.length > 0) folder = storages[0];
            }

            if (!checkPermission()) return;
            if (folder != null) listItem(folder);
        });
    }

    @Override
    protected void onStop() {
        super.onStop();
        currentState.changeTo(AppState.Mode.IDLE);

        var saveEditor = preferences.getSharedPreferences().edit();
        saveEditor.putBoolean(Preferences.TOGGLE_HIDDEN_KEY, allowHiddenFileDisplay);
        saveEditor.putString(Preferences.FILE_PATH_KEY, currentState.filePath);

        saveEditor.putString(Preferences.SORTER_KEY, currentState.sorterName);
        saveEditor.putBoolean(Preferences.SORTER_FLIP, currentState.sorterAscending);
        saveEditor.putInt(Preferences.THEME_KEY, currentState.theme);
        saveEditor.putInt(Preferences.ICON_SIZE_KEY, currentState.iconSize);
        saveEditor.putBoolean(Preferences.THUMBNAILS_KEY, currentState.thumbnailsEnabled);

        saveEditor.commit();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
        cancelMd5Calculation();
        if (concurrentManager.listFiles != null) concurrentManager.listFiles.cancel(true);
        if (concurrentManager.listFilesAwaitTermination != null)
            concurrentManager.listFilesAwaitTermination.cancel(true);
        clearThumbnailItems();
        executor.shutdownNow();
        dismissQuietly(openListDialog);
        dismissQuietly(detailsDialog);
        dismissQuietly(deleteConfirmationDialog);
        dismissQuietly(createDirectoryDialog);
        dismissQuietly(renameDialog);
        dismissQuietly(zipDialog);
        dismissQuietly(settingsDialog);
        if (permissionManager != null) permissionManager.dismiss();
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        if (thumbnailLoader != null) thumbnailLoader.trimMemory();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (thumbnailLoader != null && level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
            thumbnailLoader.trimMemory();
    }

    private static void dismissQuietly(Dialog dialog) {
        if (dialog == null) return;
        try {
            if (dialog.isShowing()) dialog.dismiss();
        } catch (RuntimeException ignored) {
        }
    }

    private void cancelMd5Calculation() {
        detailsRequestId++;
        if (concurrentManager.md5Calculator != null) {
            concurrentManager.md5Calculator.cancel(true);
            concurrentManager.md5Calculator = null;
        }
    }

    private boolean checkPermission() {

        permissionManager.getPermission(READ_EXTERNAL_STORAGE, "Storage access is required", false);
        permissionManager.getPermission(WRITE_EXTERNAL_STORAGE, "Storage access is required", false);

        return permissionManager.havePermission(new String[]{READ_EXTERNAL_STORAGE, WRITE_EXTERNAL_STORAGE});
    }

    private void listItem(String path) {
        if (path == null) return;
        listItem(new File(path));
    }

    /**
     * Update the directory list, displaying the folder provided.
     *
     * @param folder the folder to display contents of
     */
    private boolean updateDirectoryView(final File folder, final String filterText,
                                        final String sorterName, final boolean sorterAscending,
                                        final boolean showHidden) {
        final String folderPath = folder.getPath();
        final String folderTitle = getFolderTitle(folder);

        runOnUiThread(() -> {
            mainListView.removeAllViews();
            final TextView titleView = findViewById(R.id.title);
            if (titleView != null) titleView.setText(folderTitle);
            final TextView pathView = findViewById(R.id.path);
            if (pathView != null) pathView.setText(folderPath);

            addStatusLabel("Loading", LOADING_VIEW_ID);
            addStatusLabel("Working on files", ONGOING_OPERATION_ID);
            if (operationCount.get() == 0)
                setViewVisibility(ONGOING_OPERATION_ID, View.GONE);
        });

        if (folderAccessible(folder)) {
            final File[] items = folder.listFiles((file) -> showHidden || !file.isHidden());
            if (items == null) {
                addMessage("Access denied");
            } else if (items.length == 0) {
                addMessage("This folder is empty");
            } else {
                var sorter = switch (sorterName) {
                    case AppState.Sorters.DESCENDING_MODIFIED_TIME_SORTER_TAG ->
                            AppState.Sorters.DESCENDING_MODIFIED_TIME;
                    case AppState.Sorters.DESCENDING_FILE_SIZE_TAG ->
                            AppState.Sorters.DESCENDING_FILE_SIZE;
                    //case AppState.Sorters.DESCENDING_NAME_SORTER_TAG -> AppState.Sorters.DESCENDING_NAME;
                    default -> AppState.Sorters.DESCENDING_CHARACTER;
                };
                if (sorterAscending) {
                    Arrays.sort(items, (f1, f2) -> sorter.compare(f2, f1));
                } else {
                    Arrays.sort(items, sorter);
                }

                if (Thread.currentThread().isInterrupted()) return false;

                // folders first
                boolean hasFolders = false;
                for (File item : items) {
                    if (item.isDirectory()) {
                        if (Thread.currentThread().isInterrupted()) return false;
                        addDirectory(item);
                        hasFolders = true;
                    }
                }
                if (hasFolders) addGap(12);

                // files
                for (File item : items) {
                    if (item.isFile()) {
                        if (Thread.currentThread().isInterrupted()) return false;
                        final String fileType = FileProvider.getFileType(item);
                        switch (fileType.split("/")[0]) {
                            case "image" -> addMediaItem(R.drawable.ic_image, R.attr.textMuted, item);
                            case "video" -> addMediaItem(R.drawable.ic_video, R.attr.textMuted, item);
                            case "audio" -> addItem(R.drawable.ic_audio, R.attr.textMuted, item);
                            case "application" -> {
                                if (fileType.contains("application/octet-stream"))
                                    addItem(R.drawable.ic_unknown, R.attr.textMuted, item);
                                else
                                    addItem(R.drawable.ic_archive, R.attr.textMuted, item);
                            }
                            case "text" -> addItem(R.drawable.ic_file, R.attr.textMuted, item);
                            default -> addItem(R.drawable.ic_unknown, R.attr.textMuted, item);
                        }
                    }
                }

                // retrieve folder and driver information
                if (Build.VERSION.SDK_INT >= 9) {
                    try {
                        StatFs stat = new StatFs(folder.getPath());
                        long bytesAvailable = Build.VERSION.SDK_INT >= 18 ?
                                stat.getBlockSizeLong() * stat.getAvailableBlocksLong() :
                                (long) stat.getBlockSize() * stat.getAvailableBlocks();
                        String info = FileOperation.getReadableMemorySize(bytesAvailable) + " free";
                        if (Build.VERSION.SDK_INT >= 18) {
                            info += " of " + FileOperation.getReadableMemorySize(stat.getTotalBytes());
                        }
                        addMetaLabel(info);
                    } catch (RuntimeException ignored) {
                        // some unusual mount points cannot be queried
                    }
                }

                filterItems(filterText);
            }
        } else {
            // apps are not allowed to access these folders due to permissions in Android 11
            if (folderPath.contains("Android/data") || folderPath.contains("Android/obb")) {
                addMessage("Android/data and Android/obb are restricted on Android 11 and newer");
            } else addMessage("Access denied");
        }

        removeLoadingIndicator();
        scheduleVisibleThumbnails();
        return true;
    }

    private void removeLoadingIndicator() {
        runOnUiThread(() -> {
            final View loadingView = mainListView.findViewById(LOADING_VIEW_ID);
            if (loadingView != null) mainListView.removeView(loadingView);
        });
    }

    /**
     * filter through each item using filter text entered in filter bar
     */
    private void filter() {
        final TextView filterView = findViewById(R.id.filter);
        if (filterView != null) filterItems(filterView.getText().toString());
    }

    private void filterItems(final String filterText) {
        final String filter = filterText == null ? "" : filterText.toLowerCase(Locale.ENGLISH);
        runOnUiThread(() -> {
            forEachItem(item -> item.setVisibility(
                    item.file.getName().toLowerCase(Locale.ENGLISH).contains(filter) ? View.VISIBLE : View.GONE));
            scheduleVisibleThumbnails();
        });
    }

    private void listItem(final File folder) {
        if (folder == null || destroyed) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(() -> listItem(folder));
            return;
        }

        // A fresh listing rebuilds every ItemView, so a selection made on the
        // old views can no longer be shown reliably.
        if (currentState.mode == AppState.Mode.SELECT) {
            currentState.changeTo(AppState.Mode.IDLE);
        }

        final TextView filterView = findViewById(R.id.filter);
        if (!folder.getPath().equals(currentState.filePath)) {
            if (filterView != null) filterView.setText("");
        }

        // Keep path and parent in sync before starting the background listing.
        currentState.parent = folder.getParentFile();
        currentState.filePath = folder.getPath();

        // update flag, helps avoid concurrent list update
        if (concurrentManager.listFiles != null && concurrentManager.listFilesAwaitTermination != null) {
            concurrentManager.listFiles.cancel(true);
            try {
                concurrentManager.listFilesAwaitTermination.get();
            } catch (ExecutionException | InterruptedException | CancellationException ignored) {
            }
        }

        clearThumbnailItems();

        final String filterText = filterView == null ? "" : filterView.getText().toString();
        final String sorterName = currentState.sorterName;
        final boolean sorterAscending = currentState.sorterAscending;
        final boolean showHidden = allowHiddenFileDisplay;

        // wrapped to allow awaiting termination
        concurrentManager.listFiles = new FutureTask<>(
                () -> updateDirectoryView(folder, filterText, sorterName, sorterAscending, showHidden));
        concurrentManager.listFilesAwaitTermination = new FutureTask<>(concurrentManager.listFiles, null);
        executor.execute(concurrentManager.listFilesAwaitTermination);
    }

    private void addStatusLabel(final String text, final int id) {
        runOnUiThread(() -> {
            final TextView tv = new TextView(this);
            tv.setId(id);
            tv.setText(text);
            tv.setTextSize(12);
            tv.setTextColor(Ui.color(this, R.attr.textMuted));
            final int padH = Ui.dp(this, 12);
            final int padV = Ui.dp(this, 8);
            tv.setPadding(padH, padV, padH, padV);
            mainListView.addView(tv);
        });
    }

    private void addMessage(final String text) {
        runOnUiThread(() -> {
            final TextView tv = new TextView(this);
            tv.setText(text);
            tv.setTextSize(14);
            tv.setLineSpacing(Ui.dp(this, 4), 1f);
            tv.setTextColor(Ui.color(this, R.attr.textSecondary));
            final int padH = Ui.dp(this, 12);
            final int padV = Ui.dp(this, 16);
            tv.setPadding(padH, padV, padH, padV);
            mainListView.addView(tv);
        });
    }

    private void addMetaLabel(final String text) {
        runOnUiThread(() -> {
            final TextView tv = new TextView(this);
            tv.setText(text);
            tv.setTextSize(12);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextColor(Ui.color(this, R.attr.textMuted));
            final int padH = Ui.dp(this, 12);
            tv.setPadding(padH, Ui.dp(this, 16), padH, Ui.dp(this, 24));
            mainListView.addView(tv);
        });
    }

    private void addGap(final int heightDp) {
        runOnUiThread(() -> {
            final View gap = new View(this);
            gap.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, heightDp)));
            mainListView.addView(gap);
        });
    }

    //return true if can read
    private boolean folderAccessible(final File folder) {
        try {
            return folder.canRead();
        } catch (SecurityException e) {
            return false;
        }
    }

    private void addDirectory(final File folder) {
        addItem(R.drawable.ic_folder, R.attr.textSecondary, folder);
    }

    private void addItem(final int iconRes, final int iconColorAttr, final File file) {
        new ItemView(this, mainListView, iconRes, iconColorAttr, file, false, currentState.iconSize,
                shortTabOnButton, longPressOnButton);
    }

    private void addMediaItem(final int iconRes, final int iconColorAttr, final File file) {
        if (currentState.thumbnailsEnabled) {
            addThumbnailItem(iconRes, iconColorAttr, file);
        } else {
            addItem(iconRes, iconColorAttr, file);
        }
    }

    private void addThumbnailItem(final int iconRes, final int iconColorAttr, final File file) {
        final ItemView item = new ItemView(this, mainListView, iconRes, iconColorAttr, file, true,
                currentState.iconSize, shortTabOnButton, longPressOnButton);
        synchronized (thumbnailItems) {
            thumbnailItems.add(item);
        }
    }

    private void clearThumbnailItems() {
        final ItemView[] snapshot;
        synchronized (thumbnailItems) {
            snapshot = thumbnailItems.toArray(new ItemView[0]);
            thumbnailItems.clear();
        }
        for (ItemView item : snapshot) item.unbindThumbnail();
    }

    private void scheduleVisibleThumbnails() {
        if (!thumbnailPassScheduled.compareAndSet(false, true)) return;
        MainThread.runDelayed(() -> {
            thumbnailPassScheduled.set(false);
            updateVisibleThumbnails();
        }, 60);
    }

    private void updateVisibleThumbnails() {
        if (destroyed || listScrollView == null || thumbnailLoader == null) return;
        final int height = listScrollView.getHeight();
        if (height <= 0) return;
        final ItemView[] snapshot;
        synchronized (thumbnailItems) {
            if (thumbnailItems.isEmpty()) return;
            snapshot = thumbnailItems.toArray(new ItemView[0]);
        }
        final int scrollY = listScrollView.getScrollY();
        final int margin = height / 2;
        final int top = scrollY - margin;
        final int bottom = scrollY + height + margin;
        final int targetPx = Ui.dp(this, ItemSize.iconDp(currentState.iconSize));
        for (ItemView item : snapshot) {
            if (item.getParent() != mainListView) continue;
            if (item.getVisibility() != View.VISIBLE) {
                item.unbindThumbnail();
                continue;
            }
            if (item.getBottom() >= top && item.getTop() <= bottom) {
                item.bindThumbnail(thumbnailLoader, targetPx);
            } else {
                item.unbindThumbnail();
            }
        }
    }

    private void selectFiles(File file, View view) {
        final ItemView item = (ItemView) view;
        if (!currentSelectedFiles.contains(file)) {
            currentSelectedFiles.add(file);
            item.setActive(true);
        } else {
            currentSelectedFiles.remove(file);
            item.setActive(false);
        }
        switch (currentSelectedFiles.size()) {
            case 1 -> {
                currentState.changeTo(AppState.Mode.SELECT);
                setViewVisibility(R.id.single_select_operation, View.VISIBLE);
            }
            case 0 -> currentState.changeTo(AppState.Mode.IDLE);
            default -> setViewVisibility(R.id.single_select_operation, View.GONE);
        }
    }

    private boolean handleBack() {
        final View menuList = findViewById(R.id.menu_list);
        if (menuList != null && menuList.getVisibility() == View.VISIBLE) {
            menuList.setVisibility(View.GONE);
            if (currentState.mode == AppState.Mode.SELECT)
                setViewVisibility(R.id.quick_selection, View.VISIBLE);
            return true;
        }

        final View driveList = findViewById(R.id.drive_list);
        if (driveList != null && driveList.getVisibility() == View.VISIBLE) {
            driveList.setVisibility(View.GONE);
            return true;
        }

        if (currentState.mode == AppState.Mode.SELECT
                || currentState.mode == AppState.Mode.PASTE
                || currentState.mode == AppState.Mode.OPEN_FILE) {
            currentState.changeTo(AppState.Mode.IDLE);
            return true;
        }

        return returnToParent();
    }

    @Override
    public void onBackPressed() {
        if (!handleBack())
            super.onBackPressed();
    }

    /**
     * tries to go back to a parent folder
     *
     * @return false if failed, else true
     */
    boolean returnToParent() {
        if (currentState.parent == null || !folderAccessible(currentState.parent))
            return false;
        listItem(currentState.parent);
        return true;
    }

    private static boolean isValidFileName(final String name) {
        if (name == null || name.isEmpty() || name.equals(".") || name.equals(".."))
            return false;
        for (int i = 0; i < name.length(); i++) {
            final char c = name.charAt(i);
            if (c == '/' || c == '\\' || c == '\0' || c == '\n' || c == '\r')
                return false;
        }
        return true;
    }

    private void setupTopBar() {
        final int iconTint = Ui.color(this, R.attr.textSecondary);
        ((ImageButton) findViewById(R.id.back_button)).setColorFilter(iconTint, PorterDuff.Mode.SRC_IN);
        ((ImageButton) findViewById(R.id.menu_button)).setColorFilter(iconTint, PorterDuff.Mode.SRC_IN);

        findViewById(R.id.back_button).setOnClickListener(v -> handleBack());

        findViewById(R.id.menu_button).setOnClickListener(v -> {
            final View menuList = findViewById(R.id.menu_list);
            if (menuList.isShown()) {
                menuList.setVisibility(View.GONE);
                if (currentState.mode == AppState.Mode.SELECT)
                    setViewVisibility(R.id.quick_selection, View.VISIBLE);
            } else {
                final View driveList = findViewById(R.id.drive_list);
                if (driveList != null) driveList.setVisibility(View.GONE);
                menuList.setVisibility(View.VISIBLE);
                setViewVisibility(R.id.quick_selection, View.GONE);
            }
        });

        ((EditText) findViewById(R.id.filter)).addTextChangedListener(new TextWatcher() {

            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {

            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {

            }

            @Override
            public void afterTextChanged(Editable s) {
                filter();
            }
        });
    }

    private void setupSettingsDialog() {
        settingsDialog = new Dialog(this, getCurrentDialogTheme());
        settingsDialog.setTitle("Settings");
        settingsContainer = new SettingsDialogContainer(this);
        settingsDialog.setContentView(settingsContainer.base);

        settingsContainer.close.setOnClickListener(v -> settingsDialog.dismiss());

        settingsContainer.theme.setOnClickListener(v -> {
            currentState.theme = switch (currentState.theme) {
                case AppState.Theme.LIGHT_THEME -> AppState.Theme.DARK_THEME;
                case AppState.Theme.DARK_THEME -> AppState.Theme.AMOLED_THEME;
                case AppState.Theme.AMOLED_THEME -> AppState.Theme.SYSTEM_THEME;
                default -> AppState.Theme.LIGHT_THEME;
            };
            preferences.getSharedPreferences().edit()
                    .putInt(Preferences.THEME_KEY, currentState.theme).apply();
            settingsDialog.dismiss();
            setTheme(getCurrentTheme());
            recreate();
        });

        settingsContainer.iconSize.setOnClickListener(v -> {
            currentState.iconSize = ItemSize.next(currentState.iconSize);
            preferences.getSharedPreferences().edit()
                    .putInt(Preferences.ICON_SIZE_KEY, currentState.iconSize).apply();
            refreshSettingsLabels();
            listItem(currentState.filePath);
        });

        settingsContainer.thumbnails.setOnClickListener(v -> {
            currentState.thumbnailsEnabled = !currentState.thumbnailsEnabled;
            preferences.getSharedPreferences().edit()
                    .putBoolean(Preferences.THUMBNAILS_KEY, currentState.thumbnailsEnabled).apply();
            refreshSettingsLabels();
            listItem(currentState.filePath);
        });

        settingsContainer.sortBy.setOnClickListener(v -> {
            currentState.sorterName = switch (currentState.sorterName) {
                case AppState.Sorters.DESCENDING_CHARACTER_SORTER_TAG ->
                        AppState.Sorters.DESCENDING_MODIFIED_TIME_SORTER_TAG;
                case AppState.Sorters.DESCENDING_MODIFIED_TIME_SORTER_TAG ->
                        AppState.Sorters.DESCENDING_FILE_SIZE_SORTER_TAG;
                default -> AppState.Sorters.DESCENDING_CHARACTER_SORTER_TAG;
            };
            preferences.getSharedPreferences().edit()
                    .putString(Preferences.SORTER_KEY, currentState.sorterName).apply();
            refreshSettingsLabels();
            listItem(currentState.filePath);
        });

        settingsContainer.sortDirection.setOnClickListener(v -> {
            currentState.sorterAscending = !currentState.sorterAscending;
            preferences.getSharedPreferences().edit()
                    .putBoolean(Preferences.SORTER_FLIP, currentState.sorterAscending).apply();
            refreshSettingsLabels();
            listItem(currentState.filePath);
        });

        settingsContainer.hidden.setOnClickListener(v -> {
            allowHiddenFileDisplay = !allowHiddenFileDisplay;
            preferences.getSharedPreferences().edit()
                    .putBoolean(Preferences.TOGGLE_HIDDEN_KEY, allowHiddenFileDisplay).apply();
            refreshSettingsLabels();
            listItem(currentState.filePath);
        });

        settingsContainer.clearCache.setOnClickListener(v -> {
            if (thumbnailLoader != null) thumbnailLoader.clearDiskCache();
            ToastHelper.showShort(this, "Thumbnail cache cleared");
        });
    }

    @SuppressLint("SetTextI18n")
    private void refreshSettingsLabels() {
        if (settingsContainer == null) return;
        settingsContainer.theme.setText("Theme: " + switch (currentState.theme) {
            case AppState.Theme.LIGHT_THEME -> "Light";
            case AppState.Theme.SYSTEM_THEME -> "System";
            case AppState.Theme.AMOLED_THEME -> "AMOLED";
            default -> "Dark";
        });
        settingsContainer.iconSize.setText(getIconSizeLabel());
        settingsContainer.thumbnails.setText("Thumbnails: " + (currentState.thumbnailsEnabled ? "On" : "Off"));
        settingsContainer.sortBy.setText(getSortByLabel());
        settingsContainer.sortDirection.setText(getSortDirectionLabel());
        settingsContainer.hidden.setText(getHiddenLabel(allowHiddenFileDisplay));
    }

    private void setupMenu() {
        setViewVisibility(R.id.menu_list, View.GONE);

        final TextView settingsButton = findViewById(R.id.menu_settings);
        settingsButton.setText("Settings");
        settingsButton.setOnClickListener(v -> {
            refreshSettingsLabels();
            setViewVisibility(R.id.menu_list, View.GONE);
            settingsDialog.show();
        });

        findViewById(R.id.menu_create_new_directory)
                .setOnClickListener(v -> {
                    ((EditText) createDirectoryDialog.findViewById(R.id.new_directory_name)).setText("");
                    createDirectoryDialog.show();
                    setViewVisibility(R.id.menu_list, View.GONE);
                });

        // ensure drive list is not visible by default
        // visibility state is required
        final LinearLayout storageList = findViewById(R.id.drive_list);
        storageList.setVisibility(View.GONE);

        findViewById(R.id.menu_quick_switch)
                .setOnClickListener(v -> {
                    setViewVisibility(R.id.menu_list, View.GONE);

                    if (storageList.getVisibility() == View.VISIBLE) {
                        storageList.setVisibility(View.GONE);
                        return;
                    }

                    // update storage list
                    storageList.removeAllViews();
                    var storages = FileOperation.getAllStorages(this);
                    final int entryGap = Ui.dp(this, 4);
                    final int ghostBackground = Ui.drawableRes(this, R.attr.ghostBackground);
                    final int textColor = Ui.color(this, R.attr.foreground);
                    boolean first = true;
                    for (var storage : storages) {
                        // skip unreadable folders
                        if (!storage.canRead()) continue;

                        var entry = new Button(this);
                        final LinearLayout.LayoutParams entryParams =
                                new LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.MATCH_PARENT,
                                        Ui.dp(this, 44)
                                );
                        if (!first) entryParams.topMargin = entryGap;
                        first = false;
                        entry.setLayoutParams(entryParams);
                        entry.setBackgroundResource(ghostBackground);
                        entry.setTextColor(textColor);
                        entry.setTextSize(14);
                        entry.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
                        entry.setText(storage.getPath());
                        entry.setOnClickListener(v2 -> {
                            listItem(storage);
                            setViewVisibility(R.id.drive_list, View.GONE);
                        });
                        storageList.addView(entry);
                    }

                    if (storageList.getChildCount() == 0) {
                        ToastHelper.showShort(this, "No storage available");
                        storageList.setVisibility(View.GONE);
                    } else {
                        storageList.setVisibility(View.VISIBLE);
                    }
                });
    }

    private void setupSingleSelectMenu() {
        findViewById(R.id.single_select_copy_path).setOnClickListener(v -> {
            copyFilePath();
            currentState.changeTo(AppState.Mode.IDLE);
        });

        findViewById(R.id.single_select_rename).setOnClickListener(v -> {
            if (currentSelectedFiles.isEmpty()) return;
            ((EditText) renameDialog.findViewById(R.id.new_name)).setText(currentSelectedFiles.get(0).getName());
            renameDialog.show();
        });

        findViewById(R.id.single_select_zip).setOnClickListener(v -> openZipDialog());
    }

    private void setupSelectMenu() {
        findViewById(R.id.select_cut).setOnClickListener(v -> {
            isCutElseCopy = true;
            currentState.changeTo(AppState.Mode.PASTE);
        });
        findViewById(R.id.select_copy).setOnClickListener(v -> {
            isCutElseCopy = false;
            currentState.changeTo(AppState.Mode.PASTE);
        });
        findViewById(R.id.select_zip).setOnClickListener(v -> openZipDialog());

        findViewById(R.id.select_delete).setOnClickListener(v -> {
            if (currentSelectedFiles.isEmpty()) return;
            StringBuilder list = new StringBuilder();
            for (int i = 0; i < currentSelectedFiles.size(); i++) {
                if (i > 0) list.append("\n");
                list.append(currentSelectedFiles.get(i).getName());
            }
            deleteConfirmationDialogContainer.deleteList.setText(list.toString());
            deleteConfirmationDialog.show();
        });
        findViewById(R.id.select_cancel).setOnClickListener(v -> currentState.changeTo(AppState.Mode.IDLE));

        findViewById(R.id.select_all)
                .setOnClickListener(v -> forEachItem(item -> {
                            if (item.getVisibility() == View.VISIBLE && !currentSelectedFiles.contains(item.file)) {
                                selectFiles(item.file, item);
                            }
                        })
                );

        findViewById(R.id.invert_select_all)
                .setOnClickListener(v -> forEachItem(item -> {
                    if (item.getVisibility() == View.VISIBLE) selectFiles(item.file, item);
                }));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.DONUT) {
            findViewById(R.id.share_selected)
                    .setOnClickListener(v -> {
                        final File[] files = getSelectedFiles();
                        if (files.length == 0) return;
                        fopen.share(files);
                        currentState.changeTo(AppState.Mode.IDLE);
                    });
        } else {
            setViewVisibility(R.id.share_selected, View.GONE);
        }
    }

    private void beginOperation() {
        operationCount.incrementAndGet();
        setViewVisibility(ONGOING_OPERATION_ID, View.VISIBLE);
    }

    private void endOperation() {
        if (operationCount.decrementAndGet() <= 0) {
            operationCount.set(0);
            setViewVisibility(ONGOING_OPERATION_ID, View.GONE);
        }
    }

    private void setupPasteMenu() {
        findViewById(R.id.paste_paste).setOnClickListener(v -> {
            final File[] selectedFiles = getSelectedFiles();
            final String destinationPath = currentState.filePath;
            final boolean cut = isCutElseCopy;
            currentState.changeTo(AppState.Mode.IDLE);
            if (selectedFiles.length == 0 || destinationPath == null) return;

            beginOperation();
            executor.execute(() -> {
                try {
                    for (File file : selectedFiles) {
                        final File dst = new File(destinationPath, file.getName());
                        final boolean success = cut ? FileOperation.move(file, dst) : FileOperation.copy(file, dst);
                        if (!success) {
                            ToastHelper.showShort(getApplicationContext(), "Could not paste " + file.getName());
                        }
                    }
                } finally {
                    endOperation();
                    runOnUiThread(() -> {
                        if (!isFinishing() && !destroyed) listItem(currentState.filePath);
                    });
                }
            });
        });
        findViewById(R.id.paste_cancel).setOnClickListener(v -> currentState.changeTo(AppState.Mode.IDLE));
    }

    private void setViewVisibility(int id, int visibility) {
        runOnUiThread(() -> {
            final View view = findViewById(id);
            if (view != null) view.setVisibility(visibility);
        });
    }

    /**
     * Copies the selected file's file path and place in clipboard.
     */
    private void copyFilePath() {
        if (currentSelectedFiles.isEmpty()) return;
        ClipBoard.copyText(this, currentSelectedFiles.get(0).getAbsolutePath());
        ToastHelper.showShort(this, "Copied");
        currentState.changeTo(AppState.Mode.IDLE);
    }

    private void setupOpenListDialogue() {
        openListDialog = new Dialog(this, getCurrentDialogTheme());
        openListDialogContainer = new OpenListDialogContainer(this);
        openListDialog.setContentView(openListDialogContainer.base);
        openListDialogContainer.open.setOnClickListener(v -> {
            if (currentSelectedFiles.isEmpty()) {
                openListDialog.dismiss();
                currentState.changeTo(AppState.Mode.IDLE);
                return;
            }
            final File file = currentSelectedFiles.get(0);
            openListDialog.dismiss();
            fopen.open(file);
            currentState.changeTo(AppState.Mode.IDLE);
        });
        openListDialogContainer.extract.setOnClickListener(v -> {
            if (currentSelectedFiles.isEmpty()) {
                openListDialog.dismiss();
                currentState.changeTo(AppState.Mode.IDLE);
                return;
            }
            final File file = currentSelectedFiles.get(0);
            openListDialog.dismiss();
            currentState.changeTo(AppState.Mode.IDLE);
            extractArchive(file);
        });

        detailsDialog = new Dialog(this, getCurrentDialogTheme());
        var detailsDialogContainer = new DetailsDialogContainer(this);
        detailsDialog.setContentView(detailsDialogContainer.base);
        detailsDialog.setOnCancelListener(d -> cancelMd5Calculation());

        openListDialogContainer.details.setOnClickListener(v -> {
            if (currentSelectedFiles.isEmpty()) {
                openListDialog.dismiss();
                currentState.changeTo(AppState.Mode.IDLE);
                return;
            }
            final File file = currentSelectedFiles.get(0);
            openListDialog.dismiss();
            currentState.changeTo(AppState.Mode.IDLE);

            cancelMd5Calculation();
            final int requestId = detailsRequestId;

            detailsDialog.setTitle("Details: " + file.getName());
            detailsDialogContainer.size.setText(FileOperation.getReadableMemorySize(file.length()) + " (" + file.length() + " B)");
            detailsDialogContainer.lastModified.setText(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH).format(file.lastModified()));
            detailsDialogContainer.mime.setText(FileProvider.getFileType(file));
            detailsDialogContainer.md5.setText("Calculating");
            detailsDialogContainer.copyMd5.setOnClickListener(null);
            detailsDialogContainer.checkMd5.setOnClickListener(null);
            detailsDialog.show();

            concurrentManager.md5Calculator = executor.submit(() -> {
                String md5hash = FileOperation.getMD5(getApplicationContext(), file);
                // returns null if some error happened or interruption
                if (md5hash == null) return;
                runOnUiThread(() -> {
                    if (destroyed || isFinishing() || requestId != detailsRequestId || !detailsDialog.isShowing()) return;
                    detailsDialogContainer.md5.setText(md5hash);
                    detailsDialogContainer.copyMd5.setOnClickListener((b2) -> {
                        ClipBoard.copyText(this, md5hash);
                        ToastHelper.showShort(this, "Copied");
                    });
                    detailsDialogContainer.checkMd5.setOnClickListener((b2) -> {
                        if (ClipBoard.getClipboardText(this).equalsIgnoreCase(md5hash)) {
                            ToastHelper.showShort(this, "Checksum matches");
                        } else {
                            ToastHelper.showShort(this, "Checksum does not match");
                        }
                    });
                });
            });
        });

        openListDialogContainer.share.setOnClickListener(v -> {
            final File[] files = getSelectedFiles();
            openListDialog.dismiss();
            if (files.length > 0) fopen.share(files);
            currentState.changeTo(AppState.Mode.IDLE);
        });

        openListDialogContainer.cancel.setOnClickListener(v -> {
            openListDialog.dismiss();
            currentState.changeTo(AppState.Mode.IDLE);
        });
        openListDialog.setOnCancelListener(d -> currentState.changeTo(AppState.Mode.IDLE));
    }

    File[] getSelectedFiles() {
        return currentSelectedFiles.toArray(new File[0]);
    }

    private void setupRenameDialog() {
        renameDialog = new Dialog(this, getCurrentDialogTheme());
        renameDialog.setTitle("Rename file or folder");
        renameDialog.setContentView(R.layout.rename_confirmation);
        renameDialog.findViewById(R.id.rename_rename)
                .setOnClickListener(
                        v -> {
                            if (currentSelectedFiles.isEmpty()) {
                                renameDialog.dismiss();
                                return;
                            }
                            String name = ((EditText) renameDialog.findViewById(R.id.new_name)).getText().toString().trim();
                            File src = currentSelectedFiles.get(0);
                            File parent = src.getParentFile();
                            if (name.equals(src.getName())) {
                                renameDialog.dismiss();
                                currentState.changeTo(AppState.Mode.IDLE);
                                return;
                            }
                            if (!isValidFileName(name) || parent == null) {
                                ToastHelper.showShort(this, "Enter a valid name");
                                return;
                            }
                            File dst = new File(parent, name);
                            if (dst.exists()) {
                                ToastHelper.showShort(this, "That name is already in use");
                                return;
                            }
                            if (!FileOperation.rename(src, dst)) {
                                ToastHelper.showShort(this, dst.exists() ? "That name is already in use" : "Could not rename");
                                return;
                            }
                            renameDialog.dismiss();
                            currentState.changeTo(AppState.Mode.IDLE);
                            listItem(currentState.filePath);
                        }
                );
        renameDialog.findViewById(R.id.rename_cancel)
                .setOnClickListener(
                        v -> {
                            renameDialog.dismiss();
                            currentState.changeTo(AppState.Mode.IDLE);
                        }
                );
    }

    private void setupDeleteDialog() {
        deleteConfirmationDialog = new Dialog(this, getCurrentDialogTheme());
        deleteConfirmationDialog.setCancelable(false);
        deleteConfirmationDialog.setTitle("Delete selected items?");
        deleteConfirmationDialogContainer = new DeleteConfirmationDialogContainer(this);
        deleteConfirmationDialog.setContentView(deleteConfirmationDialogContainer.base);
        deleteConfirmationDialogContainer.delete.setOnClickListener(v -> {
            final File[] selectedFiles = getSelectedFiles();
            deleteConfirmationDialog.dismiss();
            currentState.changeTo(AppState.Mode.IDLE);
            if (selectedFiles.length == 0) return;

            beginOperation();
            executor.execute(() -> {
                try {
                    for (File file : selectedFiles) {
                        if (!FileOperation.delete(file)) {
                            ToastHelper.showShort(getApplicationContext(), "Could not delete " + file.getName());
                        }
                    }
                } finally {
                    endOperation();
                    runOnUiThread(() -> {
                        if (!isFinishing() && !destroyed) listItem(currentState.filePath);
                    });
                }
            });
        });
        deleteConfirmationDialogContainer.cancel.setOnClickListener(v -> {
            deleteConfirmationDialog.dismiss();
            currentState.changeTo(AppState.Mode.IDLE);
        });
    }

    private void setupCreateDirectoryDialog() {
        createDirectoryDialog = new Dialog(this, getCurrentDialogTheme());
        createDirectoryDialog.setTitle("New folder");
        createDirectoryDialog.setContentView(R.layout.new_directory);
        createDirectoryDialog.findViewById(R.id.new_directory_cancel).setOnClickListener(v -> createDirectoryDialog.dismiss());
        createDirectoryDialog.findViewById(R.id.new_directory_create).setOnClickListener(v -> {
            EditText namer = createDirectoryDialog.findViewById(R.id.new_directory_name);
            var name = namer.getText().toString().trim();
            if (!isValidFileName(name)) {
                ToastHelper.showShort(this, "Enter a valid folder name");
                return;
            }
            final String currentPath = currentState.filePath;
            if (currentPath == null) {
                ToastHelper.showShort(this, "Open a folder first");
                return;
            }
            var folder = new File(currentPath, name);
            if (folder.exists()) {
                ToastHelper.showShort(this, "That folder already exists");
                return;
            }
            if (!folder.mkdirs()) {
                ToastHelper.showShort(this, "Could not create folder");
                return;
            }
            namer.setText("");
            createDirectoryDialog.dismiss();
            listItem(currentPath);
        });
    }

    private void openZipDialog() {
        final File[] selection = getSelectedFiles();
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
        ((EditText) zipDialog.findViewById(R.id.zip_name_input)).setText(suggestion);
        zipDialog.show();
    }

    private void setupZipDialog() {
        zipDialog = new Dialog(this, getCurrentDialogTheme());
        zipDialog.setTitle("Create ZIP");
        zipDialog.setContentView(R.layout.zip_name);
        zipDialog.findViewById(R.id.zip_name_cancel).setOnClickListener(v -> zipDialog.dismiss());
        zipDialog.findViewById(R.id.zip_name_create).setOnClickListener(v -> {
            final File[] selection = getSelectedFiles();
            if (selection.length == 0) {
                zipDialog.dismiss();
                return;
            }
            String name = ((EditText) zipDialog.findViewById(R.id.zip_name_input)).getText().toString().trim();
            if (name.isEmpty()) {
                ToastHelper.showShort(this, "Enter an archive name");
                return;
            }
            if (!name.toLowerCase(Locale.ENGLISH).endsWith(".zip")) name = name + ".zip";
            if (!isValidFileName(name)) {
                ToastHelper.showShort(this, "Enter a valid name");
                return;
            }
            final String currentPath = currentState.filePath;
            if (currentPath == null) {
                ToastHelper.showShort(this, "Open a folder first");
                return;
            }
            final File target = new File(currentPath, name);
            if (target.exists()) {
                ToastHelper.showShort(this, "That name is already in use");
                return;
            }
            zipDialog.dismiss();
            currentState.changeTo(AppState.Mode.IDLE);
            final String archiveName = name;
            beginOperation();
            executor.execute(() -> {
                boolean created = false;
                try {
                    created = ZipOperation.create(selection, target);
                } finally {
                    endOperation();
                }
                final boolean success = created;
                runOnUiThread(() -> {
                    ToastHelper.showShort(getApplicationContext(), success
                            ? "Created " + archiveName : "Could not create " + archiveName);
                    if (!isFinishing() && !destroyed) listItem(currentState.filePath);
                });
            });
        });
    }

    private void extractArchive(final File zip) {
        final File parent = zip.getParentFile();
        if (parent == null) {
            ToastHelper.showShort(this, "Could not extract " + zip.getName());
            return;
        }
        final File destination = uniqueExtractDir(parent, zip);
        beginOperation();
        executor.execute(() -> {
            boolean extracted = false;
            try {
                extracted = ZipOperation.extract(zip, destination);
            } finally {
                endOperation();
            }
            final boolean success = extracted;
            runOnUiThread(() -> {
                ToastHelper.showShort(getApplicationContext(), success
                        ? "Extracted to " + destination.getName()
                        : "Could not extract " + zip.getName());
                if (!isFinishing() && !destroyed) listItem(currentState.filePath);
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

    /**
     * Loop call function for each entry item stored in mainListView.
     * Must be called in uiThread to avoid threading issues.
     *
     * @param forEachItemFunctionalInterface function to be run against each item in mainListView
     */
    private void forEachItem(ForEachItemFunctionalInterface forEachItemFunctionalInterface) {
        View v;
        for (int i = 0; i < mainListView.getChildCount(); i++) {
            v = mainListView.getChildAt(i);
            if (v instanceof ItemView item)
                forEachItemFunctionalInterface.forEachItem(item);
        }
    }

    /**
     * functional interface for forEachItem
     */
    private interface ForEachItemFunctionalInterface {
        void forEachItem(ItemView item);
    }

    private class AppState {

        private String sorterName;
        private boolean sorterAscending;

        private String filePath;
        private File parent;
        private int theme;
        private int iconSize;
        private boolean thumbnailsEnabled;
        byte mode;

        @TargetApi(Build.VERSION_CODES.FROYO)
        static final class Theme {

            @SuppressLint("InlinedApi")
            static final int LIGHT_THEME = Configuration.UI_MODE_NIGHT_NO;
            @SuppressLint("InlinedApi")
            static final int DARK_THEME = Configuration.UI_MODE_NIGHT_YES;
            static final int AMOLED_THEME = 0x40;
            @TargetApi(Build.VERSION_CODES.FROYO)
            static final int SYSTEM_THEME = -1;

        }

        static final class Sorters {
            private static final Comparator<Long> LONG_COMPARATOR = (i1, i2) ->
                    i1 < i2 ? -1 : (i1 > i2 ? 1 : 0);

            static final Comparator<File> DESCENDING_CHARACTER = (f1, f2) -> f2.getName().compareToIgnoreCase(f1.getName());
            static final String DESCENDING_CHARACTER_SORTER_TAG = "character";

            static final Comparator<File> DESCENDING_MODIFIED_TIME = (f1, f2) -> LONG_COMPARATOR.compare(f2.lastModified(), f1.lastModified());
            static final String DESCENDING_MODIFIED_TIME_SORTER_TAG = "modified";

            static final Comparator<File> DESCENDING_FILE_SIZE = (f1, f2) -> LONG_COMPARATOR.compare(f2.length(), f1.length());
            static final String DESCENDING_FILE_SIZE_TAG = "size";
        }

        static final class Mode {

            static final byte IDLE = 0;
            static final byte SELECT = 1;
            static final byte PASTE = 2;
            static final byte OPEN_FILE = 3;
        }

        void enterIdle() {
            setViewVisibility(R.id.paste_operation, View.GONE);
            setViewVisibility(R.id.select_operation, View.GONE);
            setViewVisibility(R.id.quick_selection, View.GONE);
            setViewVisibility(R.id.single_select_operation, View.GONE);
            forEachItem(item -> item.setActive(false));
            currentSelectedFiles.clear();
        }

        void enterSelect() {
            setViewVisibility(R.id.paste_operation, View.GONE);
            setViewVisibility(R.id.select_operation, View.VISIBLE);
            setViewVisibility(R.id.quick_selection, View.VISIBLE);
            setViewVisibility(R.id.menu_list, View.GONE);
        }

        void enterPaste() {
            setViewVisibility(R.id.select_operation, View.GONE);
            setViewVisibility(R.id.quick_selection, View.GONE);
            setViewVisibility(R.id.paste_operation, View.VISIBLE);
            setViewVisibility(R.id.single_select_operation, View.GONE);
        }

        void enterOpenFile() {
            // empty
        }

        AppState() {
            mode = Mode.IDLE;
        }

        public void changeTo(byte state) {
            mode = state;
            MainThread.run(() -> {
                switch (state) {
                    case Mode.SELECT -> enterSelect();
                    case Mode.PASTE -> enterPaste();
                    case Mode.OPEN_FILE -> enterOpenFile();
                    // case idle -> enterIdle();
                    default -> enterIdle();
                }
            });
        }
    }

    private class ShortTabOnButton implements View.OnClickListener {
        @Override
        public void onClick(final View view) {
            final File file = ((ItemView) view).file;
            if (!checkPermission())
                return;

            if (currentState.mode == AppState.Mode.SELECT) {
                selectFiles(file, view);
            } else if (currentState.mode == AppState.Mode.PASTE) {
                // While a cut/copy is pending, only browsing into folders is allowed.
                if (file.isDirectory()) {
                    listItem(file);
                }
            } else if (currentState.mode == AppState.Mode.IDLE) {
                if (file.isDirectory()) {
                    listItem(file);
                } else {
                    currentState.changeTo(AppState.Mode.OPEN_FILE);
                    currentSelectedFiles.clear();
                    currentSelectedFiles.add(file);

                    openListDialog.setTitle(file.getName());
                    openListDialogContainer.extract.setVisibility(
                            ZipOperation.isZip(file) ? View.VISIBLE : View.GONE);
                    openListDialog.show();
                }
            }
        }
    }

    private class LongPressOnButton implements View.OnLongClickListener {
        @Override
        public boolean onLongClick(final View view) {
            if (fopen.isRequestDocument) return true;
            if (currentState.mode == AppState.Mode.IDLE || currentState.mode == AppState.Mode.SELECT) {
                if (currentState.mode == AppState.Mode.IDLE) {
                    currentState.changeTo(AppState.Mode.SELECT);
                }
                final File file = ((ItemView) view).file;
                selectFiles(file, view);
            }
            return true;
        }
    }
}
