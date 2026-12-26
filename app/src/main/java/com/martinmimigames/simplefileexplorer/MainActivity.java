package com.martinmimigames.simplefileexplorer;

import android.Manifest;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.StatFs;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.*;
import com.martinmimigames.simplefileexplorer.layout.DeleteConfirmationDialogContainer;
import com.martinmimigames.simplefileexplorer.layout.DetailsDialogContainer;
import com.martinmimigames.simplefileexplorer.layout.OpenListDialogContainer;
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
    private static final int HIGHLIGHT_COLOR = 0xFF00A4C9;
    private static final int NOTIFICATION_REQUEST_CODE = 4202;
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
    private int width;
    private boolean isCutElseCopy;
    private PermissionManager permissionManager;
    private Dialog openListDialog;
    private OpenListDialogContainer openListDialogContainer;
    private Dialog deleteConfirmationDialog;
    private DeleteConfirmationDialogContainer deleteConfirmationDialogContainer;
    private Dialog createDirectoryDialog;
    private Dialog renameDialog;
    private Dialog detailsDialog;
    private DetailsDialogContainer detailsDialogContainer;
    private final Preferences preferences;
    private ConcurrentManager concurrentManager;
    private ZipController zipController;
    private SettingsController settingsController;
    private BroadcastReceiver zipTaskReceiver;
    private boolean zipTaskRunning;
    private String pendingZipMode;
    private String[] pendingZipSources;
    private String pendingZipTarget;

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
        styleSelectionBars();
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
        }

        preferences.onCreate(this);

        var save = preferences.getSharedPreferences();
        currentState.showHidden = save.getBoolean(Preferences.TOGGLE_HIDDEN_KEY, false);
        currentState.sorterName = save.getString(Preferences.SORTER_KEY, AppState.Sorters.DESCENDING_CHARACTER_SORTER_TAG);
        currentState.sorterAscending = save.getBoolean(Preferences.SORTER_FLIP, true);
        currentState.theme = save.getInt(Preferences.THEME_KEY, (Build.VERSION.SDK_INT >= Build.VERSION_CODES.FROYO) ? AppState.Theme.SYSTEM_THEME : AppState.Theme.DARK_THEME);

        setTheme(getCurrentTheme());

        setContentView(R.layout.activity_main);

        permissionManager = new PermissionManager(this);

        final Intent intent = getIntent();
        final String action = intent == null ? null : intent.getAction();
        if (Intent.ACTION_OPEN_DOCUMENT.equals(action) || Intent.ACTION_GET_CONTENT.equals(action)) {
            fopen.isRequestDocument = true;
            setResult(RESULT_CANCELED);
        } else {
            fopen.isRequestDocument = false;
        }

        mainListView = findViewById(R.id.list);

        width = Resources.getSystem().getDisplayMetrics().widthPixels;
        zipController = new ZipController(this);
        settingsController = new SettingsController(this);
        registerZipReceiver();
        if (ZipTaskService.isRunning()) {
            zipTaskRunning = true;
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
        changeMode(AppState.Mode.IDLE);

        var saveEditor = preferences.getSharedPreferences().edit();
        saveEditor.putBoolean(Preferences.TOGGLE_HIDDEN_KEY, currentState.showHidden);
        saveEditor.putString(Preferences.FILE_PATH_KEY, currentState.filePath);

        saveEditor.putString(Preferences.SORTER_KEY, currentState.sorterName);
        saveEditor.putBoolean(Preferences.SORTER_FLIP, currentState.sorterAscending);
        saveEditor.putInt(Preferences.THEME_KEY, currentState.theme);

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
        executor.shutdownNow();
        dismissQuietly(openListDialog);
        dismissQuietly(detailsDialog);
        dismissQuietly(deleteConfirmationDialog);
        dismissQuietly(createDirectoryDialog);
        dismissQuietly(renameDialog);
        if (zipController != null) zipController.dismiss();
        if (settingsController != null) settingsController.dismiss();
        if (zipTaskReceiver != null) {
            try {
                unregisterReceiver(zipTaskReceiver);
            } catch (RuntimeException ignored) {
            }
            zipTaskReceiver = null;
        }
        if (permissionManager != null) permissionManager.dismiss();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != NOTIFICATION_REQUEST_CODE) return;
        final String mode = pendingZipMode;
        final String[] sources = pendingZipSources;
        final String target = pendingZipTarget;
        pendingZipMode = null;
        pendingZipSources = null;
        pendingZipTarget = null;
        if (mode != null && sources != null) {
            startZipService(mode, sources, target);
        }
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

        runOnUiThread(() -> {
            mainListView.removeAllViews();
            final TextView titleView = findViewById(R.id.title);
            if (titleView != null) titleView.setText(folderPath);

            // create process indicator
            addIdDialog("Loading...", 16, LOADING_VIEW_ID);
            addIdDialog("cutting/copying/deleting files...", 16, ONGOING_OPERATION_ID);
            if (operationCount.get() == 0)
                setViewVisibility(ONGOING_OPERATION_ID, View.GONE);
            updatePasteButtonState();
        });

        if (folderAccessible(folder)) {
            final File[] items = folder.listFiles((file) -> showHidden || !file.isHidden());
            if (items == null) {
                addDialog("Access Denied", 16);
            } else if (items.length == 0) {
                addDialog("Empty folder!", 16);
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

                // print folders items
                boolean hasFolders = false;
                for (File item : items) {
                    if (item.isDirectory()) {
                        if (!hasFolders) {
                            addDialog("", 10);
                            hasFolders = true;
                        }
                        // if need to update, immediate return to avoid unwanted writing the list from concurrency
                        if (Thread.currentThread().isInterrupted()) return false;

                        addDirectory(item);
                    }
                }

                // print file items
                boolean hasFiles = false;
                for (File item : items)
                    if (item.isFile()) {
                        if (!hasFiles) {
                            addDialog("", 10);
                            hasFiles = true;
                        }
                        // if need to update, immediate return to avoid unwanted writing the list from concurrency
                        if (Thread.currentThread().isInterrupted()) return false;

                        final String fileType = FileProvider.getFileType(item);
                        switch (fileType.split("/")[0]) {
                            case "image" -> addItem(getImageView(R.drawable.picture), item);
                            case "video" -> addItem(getImageView(R.drawable.video), item);
                            case "audio" -> addItem(getImageView(R.drawable.audio), item);
                            case "application" -> {
                                if (fileType.contains("application/octet-stream"))
                                    addItem(getImageView(R.drawable.unknown), item);
                                else
                                    addItem(getImageView(R.drawable.archive), item);
                            }
                            case "text" -> addItem(getImageView(R.drawable.file), item);
                            default -> addItem(getImageView(R.drawable.unknown), item);
                        }
                    }

                addDialog("", 10);

                // retrieve folder and driver information
                if (Build.VERSION.SDK_INT >= 9) {
                    try {
                        StatFs stat = new StatFs(folder.getPath());
                        long bytesAvailable = Build.VERSION.SDK_INT >= 18 ?
                                stat.getBlockSizeLong() * stat.getAvailableBlocksLong() :
                                (long) stat.getBlockSize() * stat.getAvailableBlocks();
                        String info = "Available size: " + FileOperation.getReadableMemorySize(bytesAvailable);
                        if (Build.VERSION.SDK_INT >= 18) {
                            bytesAvailable = stat.getTotalBytes();
                            info += "\nCapacity size: " + FileOperation.getReadableMemorySize(bytesAvailable);
                        }
                        // add slight padding
                        addDialog(info + "\n", 16);
                    } catch (RuntimeException ignored) {
                        // some unusual mount points cannot be queried
                    }
                }

                filterItems(filterText);
            }
        } else {
            // apps are not allowed to access these folders due to permissions in Android 11
            if (folderPath.contains("Android/data") || folderPath.contains("Android/obb")) {
                addDialog("For android 11 or higher, Android/data and Android/obb is refused access.\n", 16);
            } else addDialog("Access Denied", 16);
        }

        removeLoadingIndicator();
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
        runOnUiThread(() -> forEachItem(item -> item.setVisibility(
                item.file.getName().toLowerCase(Locale.ENGLISH).contains(filter) ? View.VISIBLE : View.GONE)));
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

    private void addIdDialog(final String dialog, final int textSize, final int id) {
        final TextView tv = new TextView(this);
        tv.setText(dialog);
        tv.setBackgroundColor(Color.TRANSPARENT);
        tv.setTextSize(textSize);
        tv.setId(id);

        runOnUiThread(() -> mainListView.addView(tv));
    }

    private void addDialog(final String dialog, final int textSize) {
        addIdDialog(dialog, textSize, View.NO_ID);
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
        addItem(getImageView(R.drawable.folder), folder);
    }

    private void addItem(final ImageView imageView, final File file) {
        new ItemView(this, mainListView, imageView, file, width, shortTabOnButton, longPressOnButton);
    }

    private ImageView getImageView(int imageId) {
        final ImageView imageView = new ImageView(this);
        imageView.setImageResource(imageId);
        final int width10 = width / 8;
        imageView.setAdjustViewBounds(true);
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageView.setMinimumWidth(width10);
        imageView.setMinimumHeight(width10);
        imageView.setMaxWidth(width10);
        imageView.setMaxHeight(width10);
        return imageView;
    }

    private void selectFiles(File file, View view) {
        if (!currentSelectedFiles.contains(file)) {
            currentSelectedFiles.add(file);
            view.setBackgroundColor(HIGHLIGHT_COLOR);
        } else {
            currentSelectedFiles.remove(file);
            view.setBackgroundColor(Color.TRANSPARENT);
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
        final android.widget.ImageButton storageButton = findViewById(R.id.storage_button);
        if (storageButton != null) {
            storageButton.setColorFilter(Ui.foreground(this));
            storageButton.setOnClickListener(v -> toggleStorageMenu());
        }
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
        for (var storage : storages) {
            // skip unreadable folders
            if (!storage.canRead()) continue;

            var entry = new Button(this);
            entry.setLayoutParams(
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                    )
            );
            entry.setText(storage.getPath());
            entry.setOnClickListener(v2 -> {
                storageList.setVisibility(View.GONE);
                listItem(storage);
            });
            storageList.addView(entry);
        }

        if (storageList.getChildCount() == 0) {
            ToastHelper.showShort(this, "No readable storage found");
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

        findViewById(R.id.single_select_share).setOnClickListener(v -> shareSelection());
        findViewById(R.id.single_select_more).setOnClickListener(v -> showSelectionMoreDialog());
    }

    private void setupSelectMenu() {
        findViewById(R.id.select_cut).setOnClickListener(v -> startCutOrCopy(true));
        findViewById(R.id.select_copy).setOnClickListener(v -> startCutOrCopy(false));
        findViewById(R.id.select_share).setOnClickListener(v -> shareSelection());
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

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.DONUT) {
            findViewById(R.id.share_selected).setOnClickListener(v -> shareSelection());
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
            if (!isPasteApplicable()) {
                ToastHelper.showShort(this, "Nothing to paste here");
                return;
            }
            final File[] selectedFiles = getSelectedFiles();
            final String destinationPath = currentState.filePath;
            final boolean cut = isCutElseCopy;
            changeMode(AppState.Mode.IDLE);
            if (selectedFiles.length == 0 || destinationPath == null) return;

            beginOperation();
            executor.execute(() -> {
                try {
                    for (File file : selectedFiles) {
                        final File dst = new File(destinationPath, file.getName());
                        final boolean success = cut ? FileOperation.move(file, dst) : FileOperation.copy(file, dst);
                        if (!success) {
                            ToastHelper.showShort(getApplicationContext(), "Failed to paste " + file.getName());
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
        findViewById(R.id.paste_cancel).setOnClickListener(v -> changeMode(AppState.Mode.IDLE));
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
        ToastHelper.showShort(this, "copied");
        changeMode(AppState.Mode.IDLE);
    }

    @SuppressWarnings("deprecation")
    private void styleSelectionBars() {
        final int[] ids = {R.id.single_select_operation, R.id.select_operation, R.id.paste_operation};
        for (int id : ids) {
            final View view = findViewById(id);
            if (view != null) view.setBackgroundDrawable(Ui.panelBackground(this));
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.DONUT) {
            final View singleShare = findViewById(R.id.single_select_share);
            if (singleShare != null) singleShare.setVisibility(View.GONE);
            final View multiShare = findViewById(R.id.select_share);
            if (multiShare != null) multiShare.setVisibility(View.GONE);
        }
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
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.DONUT) return;
        final File[] files = getSelectedFiles();
        if (files.length == 0) return;
        changeMode(AppState.Mode.IDLE);
        fopen.share(files);
    }

    private void showDeleteConfirmation() {
        if (currentSelectedFiles.isEmpty()) return;
        StringBuilder list = new StringBuilder("Proceed with delete?\n");
        for (int i = 0; i < currentSelectedFiles.size(); i++) {
            list.append(currentSelectedFiles.get(i).getName());
            if (i < currentSelectedFiles.size() - 1) {
                list.append(",\n");
            }
        }
        deleteConfirmationDialogContainer.deleteList.setText(list.toString());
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
                addMoreOption(dialog, panel, "Details", () -> {
                    dialog.dismiss();
                    changeMode(AppState.Mode.IDLE);
                    showFileDetails(file);
                });
            }
            addMoreOption(dialog, panel, "Copy path", () -> {
                dialog.dismiss();
                copyFilePath();
            });
            addMoreOption(dialog, panel, "Zip", () -> {
                dialog.dismiss();
                zipController.openDialog();
            });
            if (ZipOperation.isZip(file)) {
                addMoreOption(dialog, panel, "Browse contents", () -> {
                    dialog.dismiss();
                    changeMode(AppState.Mode.IDLE);
                    zipController.showContents(file);
                });
                addMoreOption(dialog, panel, "Extract", () -> {
                    dialog.dismiss();
                    changeMode(AppState.Mode.IDLE);
                    zipController.extract(file);
                });
            }
            addMoreOption(dialog, panel, "Cut", () -> {
                dialog.dismiss();
                startCutOrCopy(true);
            });
            addMoreOption(dialog, panel, "Copy", () -> {
                dialog.dismiss();
                startCutOrCopy(false);
            });
            addMoreOption(dialog, panel, "Delete", () -> {
                dialog.dismiss();
                showDeleteConfirmation();
            });
        } else {
            addMoreOption(dialog, panel, "Zip selected", () -> {
                dialog.dismiss();
                zipController.openDialog();
            });
            addMoreOption(dialog, panel, "Deselect all", () -> {
                dialog.dismiss();
                changeMode(AppState.Mode.IDLE);
            });
        }

        final Button done = new Button(this);
        done.setText("Done");
        done.setTextSize(15);
        done.setTextColor(Ui.foreground(this));
        final LinearLayout.LayoutParams doneParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 44));
        doneParams.topMargin = Ui.dp(this, 10);
        done.setLayoutParams(doneParams);
        done.setOnClickListener(v -> dialog.dismiss());
        panel.addView(done);
        dialog.show();
    }

    @SuppressWarnings("deprecation")
    private void addMoreOption(Dialog dialog, LinearLayout panel, String label, Runnable action) {
        final Button button = new Button(this);
        button.setText(label);
        button.setTextSize(14);
        button.setTextColor(Ui.foreground(this));
        button.setBackgroundDrawable(Ui.outlinedRow(this));
        button.setGravity(android.view.Gravity.LEFT | android.view.Gravity.CENTER_VERTICAL);
        final int padH = Ui.dp(this, 12);
        button.setPadding(padH, 0, padH, 0);
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 44));
        params.topMargin = Ui.dp(this, 4);
        button.setLayoutParams(params);
        button.setOnClickListener(v -> action.run());
        panel.addView(button);
    }

    private void updateSelectionBars() {
        final int count = currentSelectedFiles.size();
        if (count == 0) return;
        final boolean canShare = Build.VERSION.SDK_INT >= Build.VERSION_CODES.DONUT;
        if (count == 1) {
            final File file = currentSelectedFiles.get(0);
            final TextView label = findViewById(R.id.single_select_label);
            if (label != null) label.setText("Selected: " + file.getName());
            final View share = findViewById(R.id.single_select_share);
            if (share != null) share.setEnabled(canShare && file.isFile());
            final View quickShare = findViewById(R.id.share_selected);
            if (quickShare != null) quickShare.setEnabled(canShare && file.isFile());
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
            final View share = findViewById(R.id.select_share);
            if (share != null) share.setEnabled(canShare && allFiles);
            final View quickShare = findViewById(R.id.share_selected);
            if (quickShare != null) quickShare.setEnabled(canShare && allFiles);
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
        final View pasteButton = findViewById(R.id.paste_paste);
        if (pasteButton != null) pasteButton.setEnabled(isPasteApplicable());
    }

    private void showFileDetails(final File file) {
        cancelMd5Calculation();
        final int requestId = detailsRequestId;

        detailsDialog.setTitle("Details: " + file.getName());
        detailsDialogContainer.size.setText("Size: " + FileOperation.getReadableMemorySize(file.length()) + " (" + file.length() + "B)");
        detailsDialogContainer.lastModified.setText("Last modified: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(file.lastModified()));
        detailsDialogContainer.mime.setText("MIME type: " + FileProvider.getFileType(file));
        detailsDialogContainer.md5.setText("MD5: calculating...");
        detailsDialogContainer.copyMd5.setOnClickListener(null);
        detailsDialogContainer.checkMd5.setOnClickListener(null);
        detailsDialog.show();

        concurrentManager.md5Calculator = executor.submit(() -> {
            String md5hash = FileOperation.getMD5(getApplicationContext(), file);
            // returns null if some error happened or interruption
            if (md5hash == null) return;
            runOnUiThread(() -> {
                if (destroyed || isFinishing() || requestId != detailsRequestId || !detailsDialog.isShowing()) return;
                detailsDialogContainer.md5.setText("MD5: " + md5hash);
                detailsDialogContainer.copyMd5.setOnClickListener((b2) -> {
                    ClipBoard.copyText(this, md5hash);
                    ToastHelper.showShort(this, "copied");
                });
                detailsDialogContainer.checkMd5.setOnClickListener((b2) -> {
                    if (ClipBoard.getClipboardText(this).equalsIgnoreCase(md5hash)) {
                        ToastHelper.showShort(this, "MD5 match");
                    } else {
                        ToastHelper.showShort(this, "MD5 mismatch");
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
        renameDialog.setTitle("Rename File/Folder");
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
                                ToastHelper.showShort(this, "invalid name");
                                return;
                            }
                            File dst = new File(parent, name);
                            if (dst.exists()) {
                                ToastHelper.showShort(this, "name already exists");
                                return;
                            }
                            if (!FileOperation.rename(src, dst)) {
                                ToastHelper.showShort(this, dst.exists() ? "name already exists" : "Failed to rename");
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
        deleteConfirmationDialog.setTitle("Confirm delete:");
        deleteConfirmationDialogContainer = new DeleteConfirmationDialogContainer(this);
        deleteConfirmationDialog.setContentView(deleteConfirmationDialogContainer.base);
        deleteConfirmationDialogContainer.delete.setOnClickListener(v -> {
            final File[] selectedFiles = getSelectedFiles();
            deleteConfirmationDialog.dismiss();
            changeMode(AppState.Mode.IDLE);
            if (selectedFiles.length == 0) return;

            beginOperation();
            executor.execute(() -> {
                try {
                    for (File file : selectedFiles) {
                        if (!FileOperation.delete(file)) {
                            ToastHelper.showShort(getApplicationContext(), "Failed to delete " + file.getName());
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
            changeMode(AppState.Mode.IDLE);
        });
    }

    private void setupCreateDirectoryDialog() {
        createDirectoryDialog = new Dialog(this, getCurrentDialogTheme());
        createDirectoryDialog.setTitle("Create new folder");
        createDirectoryDialog.setContentView(R.layout.new_directory);
        createDirectoryDialog.findViewById(R.id.new_directory_cancel).setOnClickListener(v -> createDirectoryDialog.dismiss());
        createDirectoryDialog.findViewById(R.id.new_directory_create).setOnClickListener(v -> {
            EditText namer = createDirectoryDialog.findViewById(R.id.new_directory_name);
            var name = namer.getText().toString().trim();
            if (!isValidFileName(name)) {
                ToastHelper.showShort(this, "invalid folder name");
                return;
            }
            final String currentPath = currentState.filePath;
            if (currentPath == null) {
                ToastHelper.showShort(this, "No folder selected");
                return;
            }
            var folder = new File(currentPath, name);
            if (folder.exists()) {
                ToastHelper.showShort(this, "Folder already exists");
                return;
            }
            if (!folder.mkdirs()) {
                ToastHelper.showShort(this, "Failed to create folder");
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
        forEachItem(item -> item.setBackgroundColor(Color.TRANSPARENT));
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
    public void applyThemeAndRecreate() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.HONEYCOMB) {
            setTheme(getCurrentTheme());
            recreate();
        } else {
            ToastHelper.showShort(this, "relaunch app to apply");
        }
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

    @Override
    public void startZipTask(final String mode, final String[] sources, final String targetPath) {
        if (zipTaskRunning) {
            ToastHelper.showShort(this, "Another operation is in progress");
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.JELLY_BEAN) {
            runZipTaskLegacy(mode, sources, targetPath);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            pendingZipMode = mode;
            pendingZipSources = sources;
            pendingZipTarget = targetPath;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    NOTIFICATION_REQUEST_CODE);
            return;
        }
        startZipService(mode, sources, targetPath);
    }

    private void runZipTaskLegacy(final String mode, final String[] sources, final String targetPath) {
        zipTaskRunning = true;
        beginOperation();
        executor.execute(() -> {
            boolean ok = false;
            try {
                if (ZipTaskService.MODE_ZIP_CREATE.equals(mode)) {
                    final File[] files = new File[sources.length];
                    for (int i = 0; i < sources.length; i++) files[i] = new File(sources[i]);
                    ok = ZipOperation.create(files, new File(targetPath));
                } else {
                    ok = ZipOperation.extract(new File(sources[0]), new File(targetPath));
                }
            } finally {
                zipTaskRunning = false;
                endOperation();
            }
            final boolean success = ok;
            final String message;
            if (success) {
                message = ZipTaskService.MODE_ZIP_CREATE.equals(mode)
                        ? "Archive created" : "Archive extracted";
            } else {
                message = ZipTaskService.MODE_ZIP_CREATE.equals(mode)
                        ? "Could not create archive" : "Could not extract archive";
            }
            runOnUiThread(() -> {
                ToastHelper.showShort(getApplicationContext(), message);
                if (!isFinishing() && !destroyed) listItem(currentState.filePath);
            });
        });
    }

    private void startZipService(final String mode, final String[] sources, final String targetPath) {
        if (zipTaskRunning) {
            ToastHelper.showShort(this, "Another operation is in progress");
            return;
        }
        zipTaskRunning = true;
        beginOperation();
        final Intent intent = new Intent(this, ZipTaskService.class)
                .setAction(ZipTaskService.ACTION_START)
                .putExtra(ZipTaskService.EXTRA_MODE, mode)
                .putExtra(ZipTaskService.EXTRA_SOURCES, sources)
                .putExtra(ZipTaskService.EXTRA_TARGET, targetPath);
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent);
            else startService(intent);
        } catch (RuntimeException e) {
            zipTaskRunning = false;
            endOperation();
            ToastHelper.showShort(this, "Could not start operation");
        }
    }

    private void registerZipReceiver() {
        zipTaskReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null
                        || !ZipTaskService.ACTION_FINISHED.equals(intent.getAction())) return;
                zipTaskRunning = false;
                endOperation();
                final String status = intent.getStringExtra(ZipTaskService.EXTRA_STATUS);
                final String mode = intent.getStringExtra(ZipTaskService.EXTRA_MODE);
                final String message;
                if (ZipTaskService.STATUS_CANCELLED.equals(status)) {
                    message = "Operation cancelled";
                } else if (ZipTaskService.STATUS_COMPLETED.equals(status)) {
                    message = ZipTaskService.MODE_ZIP_CREATE.equals(mode)
                            ? "Archive created" : "Archive extracted";
                } else {
                    message = ZipTaskService.MODE_ZIP_CREATE.equals(mode)
                            ? "Could not create archive" : "Could not extract archive";
                }
                ToastHelper.showShort(getApplicationContext(), message);
                if (!isFinishing() && !destroyed) listItem(currentState.filePath);
            }
        };
        final IntentFilter filter = new IntentFilter(ZipTaskService.ACTION_FINISHED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(zipTaskReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(zipTaskReceiver, filter);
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
