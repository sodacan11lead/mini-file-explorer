package com.martinmimigames.simplefileexplorer;

import android.Manifest;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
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
import android.view.ViewTreeObserver;
import android.widget.*;
import com.martinmimigames.simplefileexplorer.layout.DeleteConfirmationDialogContainer;
import com.martinmimigames.simplefileexplorer.layout.DetailsDialogContainer;
import com.martinmimigames.simplefileexplorer.layout.OpenListDialogContainer;
import com.martinmimigames.simplefileexplorer.layout.PasteConflictDialogContainer;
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
import java.util.concurrent.atomic.AtomicInteger;

import static android.Manifest.permission.READ_EXTERNAL_STORAGE;
import static android.Manifest.permission.WRITE_EXTERNAL_STORAGE;

public class MainActivity extends Activity implements SettingsController.Host, ZipController.Host {
    private static final int ONGOING_OPERATION_ID = Integer.MAX_VALUE;
    private static final int LOADING_VIEW_ID = Integer.MAX_VALUE - 1;
    private static final int NOTIFICATION_REQUEST_CODE = 4202;
    private static final String STATE_FILTER = "state_filter";
    private static final String STATE_SCROLL = "state_scroll";
    private static final String STATE_SELECTED = "state_selected";
    private static final String STATE_MODE = "state_mode";
    private static final String STATE_CUT = "state_cut";
    private static final String STATE_TASK_MODE = "state_task_mode";
    private static final String STATE_TASK_SOURCES = "state_task_sources";
    private static final String STATE_TASK_DESTINATIONS = "state_task_destinations";
    private static final String STATE_TASK_TARGET = "state_task_target";
    private final ShortTabOnButton shortTabOnButton;
    private final LongPressOnButton longPressOnButton;
    private final ArrayList<File> currentSelectedFiles;
    private final ExecutorService executor;
    private final FileOpener fopen;
    private final AppState currentState;

    private volatile boolean destroyed;
    private final AtomicInteger operationCount = new AtomicInteger(0);
    private int detailsRequestId;
    private LinearLayout mainListView;
    private ScrollView listScrollView;
    private ThumbnailLoader thumbnailLoader;
    private ThumbnailCoordinator thumbnailCoordinator;
    private boolean isCutElseCopy;
    private PermissionManager permissionManager;
    private Dialog openListDialog;
    private Dialog deleteConfirmationDialog;
    private DeleteConfirmationDialogContainer deleteConfirmationDialogContainer;
    private Dialog createDirectoryDialog;
    private Dialog renameDialog;
    private Dialog detailsDialog;
    private DetailsDialogContainer detailsDialogContainer;
    private ZipController zipController;
    private SettingsController settingsController;
    private OpenListDialogContainer openListDialogContainer;
    private final Preferences preferences;
    private ConcurrentManager concurrentManager;
    private boolean fileTaskRunning;
    private BroadcastReceiver fileTaskReceiver;
    private String pendingFilterText;
    private int pendingScrollY;
    private String[] pendingSelectedPaths;
    private byte pendingMode = AppState.Mode.IDLE;
    private boolean pendingIsCutElseCopy;
    private String pendingTaskMode;
    private String[] pendingTaskSources;
    private String[] pendingTaskDestinations;
    private String pendingTaskTarget;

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
        setupMenu();
        setupSelectMenu();
        setupSingleSelectMenu();
        setupPasteMenu();
        setupOpenListDialogue();
        setupRenameDialog();
        setupDeleteDialog();
        setupCreateDirectoryDialog();
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (savedInstanceState != null) {
            currentState.filePath = savedInstanceState.getString(Preferences.FILE_PATH_KEY);
            pendingFilterText = savedInstanceState.getString(STATE_FILTER);
            pendingScrollY = savedInstanceState.getInt(STATE_SCROLL, 0);
            pendingSelectedPaths = savedInstanceState.getStringArray(STATE_SELECTED);
            pendingMode = savedInstanceState.getByte(STATE_MODE, AppState.Mode.IDLE);
            pendingIsCutElseCopy = savedInstanceState.getBoolean(STATE_CUT, false);
            pendingTaskMode = savedInstanceState.getString(STATE_TASK_MODE);
            pendingTaskSources = savedInstanceState.getStringArray(STATE_TASK_SOURCES);
            pendingTaskDestinations = savedInstanceState.getStringArray(STATE_TASK_DESTINATIONS);
            pendingTaskTarget = savedInstanceState.getString(STATE_TASK_TARGET);
        }

        preferences.onCreate(this);

        var save = preferences.getSharedPreferences();
        currentState.showHidden = save.getBoolean(Preferences.TOGGLE_HIDDEN_KEY, false);
        currentState.sorterName = save.getString(Preferences.SORTER_KEY, AppState.Sorters.DESCENDING_MODIFIED_TIME_SORTER_TAG);
        currentState.sorterAscending = save.getBoolean(Preferences.SORTER_FLIP, false);
        currentState.theme = save.getInt(Preferences.THEME_KEY, AppState.Theme.AMOLED_THEME);
        currentState.iconSize = ItemSize.clamp(save.getInt(Preferences.ICON_SIZE_KEY, ItemSize.DEFAULT));
        currentState.thumbnailsEnabled = save.getBoolean(Preferences.THUMBNAILS_KEY, true);

        setTheme(getCurrentTheme());

        setContentView(R.layout.activity_main);

        if (pendingFilterText != null && !pendingFilterText.isEmpty()) {
            final EditText restoredFilter = findViewById(R.id.filter);
            restoredFilter.setText(pendingFilterText);
            restoredFilter.setSelection(restoredFilter.getText().length());
        }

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
        thumbnailCoordinator = new ThumbnailCoordinator(this, listScrollView, mainListView,
                thumbnailLoader, currentState);
        listScrollView.getViewTreeObserver().addOnScrollChangedListener(
                thumbnailCoordinator::schedule);
        zipController = new ZipController(this);
        settingsController = new SettingsController(this);
        registerFileTaskReceiver();
        if (FileTaskService.isRunning()) {
            fileTaskRunning = true;
            beginOperation();
        }

        setupUI();

        // default app state is idle state
        changeMode(AppState.Mode.IDLE);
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

    @Override
    public void onSaveInstanceState(Bundle savedInstanceState) {
        super.onSaveInstanceState(savedInstanceState);
        savedInstanceState.putString(Preferences.FILE_PATH_KEY, currentState.filePath);
        final EditText filterView = findViewById(R.id.filter);
        if (filterView != null) {
            savedInstanceState.putString(STATE_FILTER, filterView.getText().toString());
        }
        if (listScrollView != null) {
            savedInstanceState.putInt(STATE_SCROLL, listScrollView.getScrollY());
        }
        savedInstanceState.putByte(STATE_MODE, currentState.mode);
        savedInstanceState.putBoolean(STATE_CUT, isCutElseCopy);
        final String[] selected = new String[currentSelectedFiles.size()];
        for (int i = 0; i < selected.length; i++) {
            selected[i] = currentSelectedFiles.get(i).getAbsolutePath();
        }
        savedInstanceState.putStringArray(STATE_SELECTED, selected);
        savedInstanceState.putString(STATE_TASK_MODE, pendingTaskMode);
        savedInstanceState.putStringArray(STATE_TASK_SOURCES, pendingTaskSources);
        savedInstanceState.putStringArray(STATE_TASK_DESTINATIONS, pendingTaskDestinations);
        savedInstanceState.putString(STATE_TASK_TARGET, pendingTaskTarget);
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
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == NOTIFICATION_REQUEST_CODE) {
            final String mode = pendingTaskMode;
            final String[] sources = pendingTaskSources;
            final String[] destinations = pendingTaskDestinations;
            final String target = pendingTaskTarget;
            pendingTaskMode = null;
            pendingTaskSources = null;
            pendingTaskDestinations = null;
            pendingTaskTarget = null;
            if (mode != null && sources != null) {
                startFileTask(mode, sources, destinations, target);
            }
            return;
        }
        if (requestCode != PermissionManager.REQUEST_CODE) return;
        if (permissionManager != null) permissionManager.onRequestPermissionsResult();
        if (permissionManager != null && permissionManager.havePermission(
                new String[]{READ_EXTERNAL_STORAGE, WRITE_EXTERNAL_STORAGE})) {
            File folder = null;
            if (currentState.filePath != null) {
                final File saved = new File(currentState.filePath);
                if (saved.exists()) folder = saved;
            }
            if (folder == null) {
                final File[] storages = FileOperation.getAllStorages(this);
                if (storages.length > 0) folder = storages[0];
            }
            if (folder != null) listItem(folder);
        } else {
            ToastHelper.showShort(this, "Storage access is required");
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) {
            changeMode(AppState.Mode.IDLE);
        }

        var saveEditor = preferences.getSharedPreferences().edit();
        saveEditor.putBoolean(Preferences.TOGGLE_HIDDEN_KEY, currentState.showHidden);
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
        if (thumbnailCoordinator != null) thumbnailCoordinator.clear();
        executor.shutdownNow();
        dismissQuietly(openListDialog);
        dismissQuietly(detailsDialog);
        dismissQuietly(deleteConfirmationDialog);
        dismissQuietly(createDirectoryDialog);
        dismissQuietly(renameDialog);
        if (zipController != null) zipController.dismiss();
        if (settingsController != null) settingsController.dismiss();
        if (permissionManager != null) permissionManager.dismiss();
        if (fileTaskReceiver != null) {
            try {
                unregisterReceiver(fileTaskReceiver);
            } catch (RuntimeException ignored) {
            }
            fileTaskReceiver = null;
        }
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
            updatePasteButtonState();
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
        runOnUiThread(this::applyPendingListState);
        thumbnailCoordinator.schedule();
        return true;
    }

    /**
     * Restores filter, selection, mode and scroll position saved across a
     * configuration change (for example screen rotation) once the new rows
     * have been added to the list.
     */
    private void applyPendingListState() {
        if (destroyed || isFinishing()) return;
        final byte mode = pendingMode;
        final String[] selected = pendingSelectedPaths;
        final int scrollY = pendingScrollY;
        final boolean cut = pendingIsCutElseCopy;
        pendingMode = AppState.Mode.IDLE;
        pendingSelectedPaths = null;
        pendingScrollY = 0;
        pendingIsCutElseCopy = false;

        if (mode != AppState.Mode.IDLE && selected != null && selected.length > 0) {
            currentSelectedFiles.clear();
            for (int i = 0; i < selected.length; i++) {
                final ItemView match = findItemByPath(selected[i]);
                if (match != null) {
                    currentSelectedFiles.add(match.file);
                    match.setActive(true);
                }
            }
            if (!currentSelectedFiles.isEmpty()) {
                if (mode == AppState.Mode.PASTE) {
                    currentState.mode = AppState.Mode.PASTE;
                    isCutElseCopy = cut;
                    enterPaste();
                } else if (mode == AppState.Mode.SELECT) {
                    currentState.mode = AppState.Mode.SELECT;
                    enterSelect();
                } else {
                    enterIdle();
                }
            } else {
                enterIdle();
            }
        }

        if (scrollY > 0) {
            final ScrollView scroll = listScrollView;
            final int targetY = scrollY;
            scroll.getViewTreeObserver().addOnGlobalLayoutListener(
                    new ViewTreeObserver.OnGlobalLayoutListener() {
                        @Override
                        public void onGlobalLayout() {
                            scroll.scrollTo(0, targetY);
                            scroll.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                        }
                    });
        }
    }

    private ItemView findItemByPath(String path) {
        for (int i = 0; i < mainListView.getChildCount(); i++) {
            final View view = mainListView.getChildAt(i);
            if (view instanceof ItemView item
                    && item.file.getAbsolutePath().equals(path)) {
                return item;
            }
        }
        return null;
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
            thumbnailCoordinator.schedule();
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
            changeMode(AppState.Mode.IDLE);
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

        thumbnailCoordinator.clear();

        final String filterText = filterView == null ? "" : filterView.getText().toString();
        final String sorterName = currentState.sorterName;
        final boolean sorterAscending = currentState.sorterAscending;
        final boolean showHidden = currentState.showHidden;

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
        thumbnailCoordinator.add(item);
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
        if (currentSelectedFiles.isEmpty()) {
            changeMode(AppState.Mode.IDLE);
        } else {
            updateSelectionBars();
            changeMode(AppState.Mode.SELECT);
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
            changeMode(AppState.Mode.IDLE);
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

    static boolean isValidFileName(final String name) {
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
        ((ImageButton) findViewById(R.id.storage_button)).setColorFilter(iconTint, PorterDuff.Mode.SRC_IN);
        ((ImageButton) findViewById(R.id.menu_button)).setColorFilter(iconTint, PorterDuff.Mode.SRC_IN);

        findViewById(R.id.back_button).setOnClickListener(v -> handleBack());
        findViewById(R.id.storage_button).setOnClickListener(v -> toggleStorageMenu());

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

    private void setupMenu() {
        setViewVisibility(R.id.menu_list, View.GONE);

        final TextView settingsButton = findViewById(R.id.menu_settings);
        settingsButton.setText("Settings");
        settingsButton.setOnClickListener(v -> {
            setViewVisibility(R.id.menu_list, View.GONE);
            settingsController.show();
        });

        findViewById(R.id.menu_create_new_directory)
                .setOnClickListener(v -> {
                    ((EditText) createDirectoryDialog.findViewById(R.id.new_directory_name)).setText("");
                    createDirectoryDialog.show();
                    setViewVisibility(R.id.menu_list, View.GONE);
                });

        // ensure drive list is not visible by default
        // visibility state is required
        findViewById(R.id.drive_list).setVisibility(View.GONE);
    }

    private void toggleStorageMenu() {
        final LinearLayout storageList = findViewById(R.id.drive_list);
        if (storageList.getVisibility() == View.VISIBLE) {
            storageList.setVisibility(View.GONE);
            return;
        }
        setViewVisibility(R.id.menu_list, View.GONE);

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
                storageList.setVisibility(View.GONE);
                listItem(storage);
            });
            storageList.addView(entry);
        }

        if (storageList.getChildCount() == 0) {
            ToastHelper.showShort(this, "No storage available");
            storageList.setVisibility(View.GONE);
        } else {
            storageList.setVisibility(View.VISIBLE);
        }
    }

    private void setupSingleSelectMenu() {
        findViewById(R.id.single_select_open).setOnClickListener(v -> openSingleSelection());

        findViewById(R.id.single_select_rename).setOnClickListener(v -> {
            if (currentSelectedFiles.isEmpty()) return;
            ((EditText) renameDialog.findViewById(R.id.new_name)).setText(currentSelectedFiles.get(0).getName());
            renameDialog.show();
        });

        findViewById(R.id.single_select_delete).setOnClickListener(v -> showDeleteConfirmation());
        findViewById(R.id.single_select_more).setOnClickListener(v -> showSelectionMoreDialog());
    }

    private void setupSelectMenu() {
        findViewById(R.id.select_cut).setOnClickListener(v -> startCutOrCopy(true));
        findViewById(R.id.select_copy).setOnClickListener(v -> startCutOrCopy(false));
        findViewById(R.id.select_delete).setOnClickListener(v -> showDeleteConfirmation());
        findViewById(R.id.select_more).setOnClickListener(v -> showSelectionMoreDialog());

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

        findViewById(R.id.share_selected).setOnClickListener(v -> shareSelection());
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
            if (!isPasteApplicable()) {
                ToastHelper.showShort(this, "Nothing to paste here");
                return;
            }
            final File[] selectedFiles = getSelectedFiles();
            final String destinationPath = currentState.filePath;
            final boolean cut = isCutElseCopy;
            if (selectedFiles.length == 0 || destinationPath == null) return;
            if (fileTaskRunning) {
                ToastHelper.showShort(this, "Another operation is in progress");
                return;
            }
            changeMode(AppState.Mode.IDLE);
            continuePasteResolution(selectedFiles, cut, destinationPath, 0,
                    new ArrayList<>(), new ArrayList<>());
        });
        findViewById(R.id.paste_cancel).setOnClickListener(v -> changeMode(AppState.Mode.IDLE));
    }

    private void continuePasteResolution(final File[] sources, final boolean cut,
                                         final String destinationPath, final int index,
                                         final ArrayList<File> acceptedSources,
                                         final ArrayList<File> acceptedTargets) {
        int i = index;
        while (i < sources.length) {
            final File source = sources[i];
            final File target = new File(destinationPath, source.getName());
            if (source.getAbsolutePath().equals(target.getAbsolutePath())) {
                // Pasting an item into the folder it already lives in.
                if (!cut) {
                    acceptedSources.add(source);
                    acceptedTargets.add(FileOperation.uniqueDestination(target));
                }
                i++;
                continue;
            }
            if (!target.exists()) {
                acceptedSources.add(source);
                acceptedTargets.add(target);
                i++;
                continue;
            }
            showPasteConflictDialog(sources, cut, destinationPath, i,
                    acceptedSources, acceptedTargets, source, target);
            return;
        }
        startPasteService(acceptedSources, acceptedTargets, cut, destinationPath);
    }

    private void showPasteConflictDialog(final File[] sources, final boolean cut,
                                         final String destinationPath, final int index,
                                         final ArrayList<File> acceptedSources,
                                         final ArrayList<File> acceptedTargets,
                                         final File source, final File target) {
        final Dialog dialog = new Dialog(this, getCurrentDialogTheme());
        dialog.setTitle("File already exists");
        final PasteConflictDialogContainer container = new PasteConflictDialogContainer(this,
                "\"" + target.getName() + "\" already exists in this folder.");
        dialog.setContentView(container.base);
        container.replace.setOnClickListener(v -> {
            dialog.dismiss();
            acceptedSources.add(source);
            acceptedTargets.add(target);
            continuePasteResolution(sources, cut, destinationPath, index + 1,
                    acceptedSources, acceptedTargets);
        });
        container.keepBoth.setOnClickListener(v -> {
            dialog.dismiss();
            acceptedSources.add(source);
            acceptedTargets.add(FileOperation.uniqueDestination(target));
            continuePasteResolution(sources, cut, destinationPath, index + 1,
                    acceptedSources, acceptedTargets);
        });
        container.skip.setOnClickListener(v -> {
            dialog.dismiss();
            continuePasteResolution(sources, cut, destinationPath, index + 1,
                    acceptedSources, acceptedTargets);
        });
        container.cancel.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    private void startPasteService(final ArrayList<File> sources,
                                   final ArrayList<File> targets,
                                   final boolean cut, final String destinationPath) {
        if (sources.isEmpty()) return;
        if (fileTaskRunning) {
            ToastHelper.showShort(this, "Another operation is in progress");
            return;
        }
        if (!cut) {
            long needed = 0L;
            for (File source : sources) needed += FileOperation.getTotalSize(source);
            final long usable = new File(destinationPath).getUsableSpace();
            if (usable > 0L && needed > usable) {
                ToastHelper.showShort(this, "Not enough free space");
                return;
            }
        }
        final String[] sourcePaths = new String[sources.size()];
        final String[] targetPaths = new String[sources.size()];
        for (int i = 0; i < sources.size(); i++) {
            sourcePaths[i] = sources.get(i).getAbsolutePath();
            targetPaths[i] = targets.get(i).getAbsolutePath();
        }
        final String mode = cut ? FileTaskService.MODE_MOVE : FileTaskService.MODE_COPY;
        ensureNotificationPermission(mode, sourcePaths, targetPaths, null);
    }

    @Override
    public void startZipTask(final String mode, final String[] sources, final String targetPath) {
        if (fileTaskRunning) {
            ToastHelper.showShort(this, "Another operation is in progress");
            return;
        }
        if (FileTaskService.MODE_ZIP_CREATE.equals(mode) && sources != null) {
            long needed = 0L;
            for (String path : sources) needed += FileOperation.getTotalSize(new File(path));
            final File targetFile = targetPath == null ? null : new File(targetPath);
            final File parent = targetFile == null ? null : targetFile.getParentFile();
            final long usable = parent == null ? 0L : parent.getUsableSpace();
            if (usable > 0L && needed > usable) {
                ToastHelper.showShort(this, "Not enough free space");
                return;
            }
        }
        ensureNotificationPermission(mode, sources, null, targetPath);
    }

    private void ensureNotificationPermission(final String mode, final String[] sources,
                                              final String[] destinations, final String target) {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            pendingTaskMode = mode;
            pendingTaskSources = sources;
            pendingTaskDestinations = destinations;
            pendingTaskTarget = target;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    NOTIFICATION_REQUEST_CODE);
            return;
        }
        startFileTask(mode, sources, destinations, target);
    }

    private void startFileTask(final String mode, final String[] sources,
                               final String[] destinations, final String target) {
        if (fileTaskRunning) {
            ToastHelper.showShort(this, "Another operation is in progress");
            return;
        }
        fileTaskRunning = true;
        beginOperation();
        final Intent intent = new Intent(this, FileTaskService.class)
                .setAction(FileTaskService.ACTION_START)
                .putExtra(FileTaskService.EXTRA_MODE, mode)
                .putExtra(FileTaskService.EXTRA_SOURCES, sources);
        if (destinations != null) {
            intent.putExtra(FileTaskService.EXTRA_DESTINATIONS, destinations);
        }
        if (target != null) {
            intent.putExtra(FileTaskService.EXTRA_TARGET, target);
        }
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent);
            else startService(intent);
        } catch (RuntimeException e) {
            fileTaskRunning = false;
            endOperation();
            ToastHelper.showShort(this, "Could not start operation");
        }
    }

    private void registerFileTaskReceiver() {
        fileTaskReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null
                        || !FileTaskService.ACTION_FINISHED.equals(intent.getAction())) return;
                fileTaskRunning = false;
                endOperation();
                final String status = intent.getStringExtra(FileTaskService.EXTRA_STATUS);
                final String mode = intent.getStringExtra(FileTaskService.EXTRA_MODE);
                final String message;
                if (FileTaskService.STATUS_CANCELLED.equals(status)) {
                    message = "Operation cancelled";
                } else if (FileTaskService.STATUS_COMPLETED.equals(status)) {
                    if (FileTaskService.MODE_ZIP_CREATE.equals(mode)) {
                        message = "Archive created";
                    } else if (FileTaskService.MODE_ZIP_EXTRACT.equals(mode)) {
                        message = "Archive extracted";
                    } else {
                        message = "Operation completed";
                    }
                } else {
                    if (FileTaskService.MODE_ZIP_CREATE.equals(mode)) {
                        message = "Could not create archive";
                    } else if (FileTaskService.MODE_ZIP_EXTRACT.equals(mode)) {
                        message = "Could not extract archive";
                    } else {
                        message = "Operation failed";
                    }
                }
                ToastHelper.showShort(getApplicationContext(), message);
                if (!isFinishing() && !destroyed) listItem(currentState.filePath);
            }
        };
        final IntentFilter filter = new IntentFilter(FileTaskService.ACTION_FINISHED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(fileTaskReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(fileTaskReceiver, filter);
        }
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
        changeMode(AppState.Mode.IDLE);
    }

    private void openSingleSelection() {
        if (currentSelectedFiles.size() != 1) return;
        final File file = currentSelectedFiles.get(0);
        final boolean directory = file.isDirectory();
        changeMode(AppState.Mode.IDLE);
        if (directory) listItem(file);
        else fopen.open(file);
    }

    private void startCutOrCopy(boolean cut) {
        final int count = currentSelectedFiles.size();
        if (count == 0) return;
        isCutElseCopy = cut;
        ToastHelper.showShort(this, count == 1
                ? "1 item ready to paste" : count + " items ready to paste");
        changeMode(AppState.Mode.PASTE);
    }

    private void shareSelection() {
        final File[] files = getSelectedFiles();
        if (files.length == 0) return;
        changeMode(AppState.Mode.IDLE);
        fopen.share(files);
    }

    private void showDeleteConfirmation() {
        if (currentSelectedFiles.isEmpty()) return;
        final int count = currentSelectedFiles.size();
        if (count == 1) {
            final File file = currentSelectedFiles.get(0);
            deleteConfirmationDialog.setTitle(file.isDirectory() ? "Delete folder?" : "Delete file?");
            deleteConfirmationDialogContainer.deleteList.setText(
                    "Do you want to delete \"" + file.getName() + "\"?");
        } else {
            final StringBuilder list = new StringBuilder("Do you want to delete these ")
                    .append(count).append(" items?\n\n");
            for (int i = 0; i < count; i++) {
                if (i > 0) list.append("\n");
                list.append(currentSelectedFiles.get(i).getName());
            }
            deleteConfirmationDialog.setTitle("Delete items?");
            deleteConfirmationDialogContainer.deleteList.setText(list.toString());
        }
        deleteConfirmationDialog.show();
    }

    private void showSelectionMoreDialog() {
        final File[] selected = getSelectedFiles();
        if (selected.length == 0) return;
        final Dialog dialog = new Dialog(this, getCurrentDialogTheme());
        dialog.setTitle("More");
        final LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        final int pad = Ui.dp(this, 16);
        panel.setPadding(pad, pad, pad, pad);
        panel.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        dialog.setContentView(panel);

        if (selected.length == 1) {
            final File file = selected[0];
            if (file.isFile()) {
                addMoreOption(panel, "Details", () -> {
                    dialog.dismiss();
                    changeMode(AppState.Mode.IDLE);
                    showFileDetails(file);
                });
            }
            addMoreOption(panel, "Copy path", () -> {
                dialog.dismiss();
                copyFilePath();
            });
            addMoreOption(panel, "Zip", () -> {
                dialog.dismiss();
                zipController.openDialog();
            });
            if (ZipOperation.isZip(file)) {
                addMoreOption(panel, "Browse contents", () -> {
                    dialog.dismiss();
                    changeMode(AppState.Mode.IDLE);
                    zipController.showContents(file);
                });
                addMoreOption(panel, "Extract", () -> {
                    dialog.dismiss();
                    changeMode(AppState.Mode.IDLE);
                    zipController.extract(file);
                });
            }
            addMoreOption(panel, "Cut", () -> {
                dialog.dismiss();
                startCutOrCopy(true);
            });
            addMoreOption(panel, "Copy", () -> {
                dialog.dismiss();
                startCutOrCopy(false);
            });
            addMoreOption(panel, "Delete", () -> {
                dialog.dismiss();
                showDeleteConfirmation();
            });
        } else {
            addMoreOption(panel, "Zip selected", () -> {
                dialog.dismiss();
                zipController.openDialog();
            });
            addMoreOption(panel, "Deselect all", () -> {
                dialog.dismiss();
                changeMode(AppState.Mode.IDLE);
            });
        }

        final Button done = new Button(this);
        done.setText("Done");
        done.setTextSize(15);
        Ui.applyPrimary(done);
        final LinearLayout.LayoutParams doneParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 44));
        doneParams.topMargin = Ui.dp(this, 10);
        done.setLayoutParams(doneParams);
        done.setOnClickListener(v -> dialog.dismiss());
        panel.addView(done);
        dialog.show();
        final android.view.Window window = dialog.getWindow();
        if (window != null) {
            final int screenWidth = getResources().getDisplayMetrics().widthPixels;
            final int width = Math.min((int) (screenWidth * 0.92f), Ui.dp(this, 420));
            window.setLayout(width, android.view.WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    @SuppressWarnings("deprecation")
    private void addMoreOption(LinearLayout panel, String label, Runnable action) {
        final Button button = new Button(this);
        button.setText(label);
        button.setTextSize(14);
        button.setTextColor(Ui.color(this, R.attr.foreground));
        button.setBackground(Ui.outlinedRow(this));
        button.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        final int padH = Ui.dp(this, 12);
        button.setPadding(padH, 0, padH, 0);
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 44));
        params.topMargin = Ui.dp(this, 4);
        button.setLayoutParams(params);
        button.setOnClickListener(v -> action.run());
        panel.addView(button);
    }

    private static void setControlEnabled(View view, boolean enabled) {
        if (view == null) return;
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : 0.4f);
    }

    private void updateSelectionBars() {
        final int count = currentSelectedFiles.size();
        if (count == 0) return;
        if (count == 1) {
            final File file = currentSelectedFiles.get(0);
            final TextView label = findViewById(R.id.single_select_label);
            if (label != null) label.setText("Selected: " + file.getName());
            setControlEnabled(findViewById(R.id.share_selected), file.isFile());
            setViewVisibility(R.id.single_select_operation, View.VISIBLE);
            setViewVisibility(R.id.select_operation, View.GONE);
        } else {
            final TextView label = findViewById(R.id.select_label);
            if (label != null) label.setText(count + " selected");
            boolean allFiles = true;
            for (File file : currentSelectedFiles) {
                if (!file.isFile()) {
                    allFiles = false;
                    break;
                }
            }
            setControlEnabled(findViewById(R.id.share_selected), allFiles);
            setViewVisibility(R.id.select_operation, View.VISIBLE);
            setViewVisibility(R.id.single_select_operation, View.GONE);
        }
    }

    private boolean isPasteApplicable() {
        if (currentSelectedFiles.isEmpty()) return false;
        final String destinationPath = currentState.filePath;
        if (destinationPath == null) return false;
        if (isCutElseCopy) {
            boolean anyValid = false;
            for (File file : currentSelectedFiles) {
                final String sourcePath = file.getAbsolutePath();
                if (destinationPath.equals(sourcePath)
                        || destinationPath.startsWith(sourcePath + File.separator)) {
                    return false;
                }
                final File parent = file.getParentFile();
                if (parent == null || !parent.getAbsolutePath().equals(destinationPath)) {
                    anyValid = true;
                }
            }
            return anyValid;
        }
        return true;
    }

    private void updatePasteButtonState() {
        setControlEnabled(findViewById(R.id.paste_paste), isPasteApplicable());
    }

    private void showFileDetails(final File file) {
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
    }

    private void setupOpenListDialogue() {
        openListDialog = new Dialog(this, getCurrentDialogTheme());
        openListDialogContainer = new OpenListDialogContainer(this);
        openListDialog.setContentView(openListDialogContainer.base);
        openListDialogContainer.open.setOnClickListener(v -> {
            if (currentSelectedFiles.isEmpty()) {
                openListDialog.dismiss();
                changeMode(AppState.Mode.IDLE);
                return;
            }
            final File file = currentSelectedFiles.get(0);
            openListDialog.dismiss();
            fopen.open(file);
            changeMode(AppState.Mode.IDLE);
        });
        openListDialogContainer.browse.setOnClickListener(v -> {
            if (currentSelectedFiles.isEmpty()) {
                openListDialog.dismiss();
                changeMode(AppState.Mode.IDLE);
                return;
            }
            final File file = currentSelectedFiles.get(0);
            openListDialog.dismiss();
            changeMode(AppState.Mode.IDLE);
            zipController.showContents(file);
        });
        openListDialogContainer.extract.setOnClickListener(v -> {
            if (currentSelectedFiles.isEmpty()) {
                openListDialog.dismiss();
                changeMode(AppState.Mode.IDLE);
                return;
            }
            final File file = currentSelectedFiles.get(0);
            openListDialog.dismiss();
            changeMode(AppState.Mode.IDLE);
            zipController.extract(file);
        });

        detailsDialog = new Dialog(this, getCurrentDialogTheme());
        detailsDialogContainer = new DetailsDialogContainer(this);
        detailsDialog.setContentView(detailsDialogContainer.base);
        detailsDialog.setOnCancelListener(d -> cancelMd5Calculation());

        openListDialogContainer.details.setOnClickListener(v -> {
            if (currentSelectedFiles.isEmpty()) {
                openListDialog.dismiss();
                changeMode(AppState.Mode.IDLE);
                return;
            }
            final File file = currentSelectedFiles.get(0);
            openListDialog.dismiss();
            changeMode(AppState.Mode.IDLE);
            showFileDetails(file);
        });

        openListDialogContainer.share.setOnClickListener(v -> {
            final File[] files = getSelectedFiles();
            openListDialog.dismiss();
            if (files.length > 0) fopen.share(files);
            changeMode(AppState.Mode.IDLE);
        });

        openListDialogContainer.cancel.setOnClickListener(v -> {
            openListDialog.dismiss();
            changeMode(AppState.Mode.IDLE);
        });
        openListDialog.setOnCancelListener(d -> changeMode(AppState.Mode.IDLE));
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
                                changeMode(AppState.Mode.IDLE);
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
                            changeMode(AppState.Mode.IDLE);
                            listItem(currentState.filePath);
                        }
                );
        renameDialog.findViewById(R.id.rename_cancel)
                .setOnClickListener(
                        v -> {
                            renameDialog.dismiss();
                            changeMode(AppState.Mode.IDLE);
                        }
                );
    }

    private void setupDeleteDialog() {
        deleteConfirmationDialog = new Dialog(this, getCurrentDialogTheme());
        deleteConfirmationDialog.setCancelable(false);
        deleteConfirmationDialog.setTitle("Delete?");
        deleteConfirmationDialogContainer = new DeleteConfirmationDialogContainer(this);
        deleteConfirmationDialog.setContentView(deleteConfirmationDialogContainer.base);
        deleteConfirmationDialogContainer.delete.setOnClickListener(v -> {
            final File[] selectedFiles = getSelectedFiles();
            deleteConfirmationDialog.dismiss();
            changeMode(AppState.Mode.IDLE);
            if (selectedFiles.length == 0) return;
            if (fileTaskRunning) {
                ToastHelper.showShort(this, "Another operation is in progress");
                return;
            }
            final String[] paths = new String[selectedFiles.length];
            for (int i = 0; i < selectedFiles.length; i++) {
                paths[i] = selectedFiles[i].getAbsolutePath();
            }
            ensureNotificationPermission(FileTaskService.MODE_DELETE, paths, null, null);
        });
        deleteConfirmationDialogContainer.cancel.setOnClickListener(v -> deleteConfirmationDialog.dismiss());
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

    private void changeMode(byte state) {
        currentState.mode = state;
        MainThread.run(() -> {
            switch (state) {
                case AppState.Mode.SELECT -> enterSelect();
                case AppState.Mode.PASTE -> enterPaste();
                case AppState.Mode.OPEN_FILE -> enterOpenFile();
                default -> enterIdle();
            }
        });
    }

    private void enterIdle() {
        setViewVisibility(R.id.paste_operation, View.GONE);
        setViewVisibility(R.id.select_operation, View.GONE);
        setViewVisibility(R.id.quick_selection, View.GONE);
        setViewVisibility(R.id.single_select_operation, View.GONE);
        forEachItem(item -> item.setActive(false));
        currentSelectedFiles.clear();
    }

    private void enterSelect() {
        setViewVisibility(R.id.paste_operation, View.GONE);
        setViewVisibility(R.id.quick_selection, View.VISIBLE);
        setViewVisibility(R.id.menu_list, View.GONE);
        updateSelectionBars();
    }

    private void enterPaste() {
        setViewVisibility(R.id.select_operation, View.GONE);
        setViewVisibility(R.id.quick_selection, View.GONE);
        setViewVisibility(R.id.single_select_operation, View.GONE);
        setViewVisibility(R.id.paste_operation, View.VISIBLE);
        updatePasteButtonState();
    }

    private void enterOpenFile() {
        // empty
    }

    // SettingsController.Host / ZipController.Host

    @Override
    public Activity activity() {
        return this;
    }

    @Override
    public AppState state() {
        return currentState;
    }

    @Override
    public Preferences preferences() {
        return preferences;
    }

    @Override
    public int dialogTheme() {
        return getCurrentDialogTheme();
    }

    @Override
    public ThumbnailLoader thumbnailLoader() {
        return thumbnailLoader;
    }

    @Override
    public void applyThemeAndRecreate() {
        setTheme(getCurrentTheme());
        recreate();
    }

    @Override
    public void refreshFolder() {
        listItem(currentState.filePath);
    }

    @Override
    public void showToast(String message) {
        ToastHelper.showShort(this, message);
    }

    @Override
    public File[] selectedFiles() {
        return getSelectedFiles();
    }

    @Override
    public ExecutorService executor() {
        return executor;
    }

    @Override
    public void leaveSelectionMode() {
        changeMode(AppState.Mode.IDLE);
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
                    changeMode(AppState.Mode.OPEN_FILE);
                    currentSelectedFiles.clear();
                    currentSelectedFiles.add(file);

                    openListDialog.setTitle(file.getName());
                    final boolean isZip = ZipOperation.isZip(file);
                    openListDialogContainer.browse.setVisibility(isZip ? View.VISIBLE : View.GONE);
                    openListDialogContainer.extract.setVisibility(isZip ? View.VISIBLE : View.GONE);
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
                    changeMode(AppState.Mode.SELECT);
                }
                final File file = ((ItemView) view).file;
                selectFiles(file, view);
            }
            return true;
        }
    }
}
