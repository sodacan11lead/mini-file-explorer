package com.martinmimigames.simplefileexplorer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Foreground service that runs copy, move and delete operations with a native
 * progress notification and a Cancel action. Uses only framework APIs.
 */
public final class FileTaskService extends Service {

    public static final String ACTION_START =
            "com.martinmimigames.simplefileexplorer.action.START_FILE_TASK";
    public static final String ACTION_CANCEL =
            "com.martinmimigames.simplefileexplorer.action.CANCEL_FILE_TASK";
    public static final String ACTION_FINISHED =
            "com.martinmimigames.simplefileexplorer.action.FILE_TASK_FINISHED";

    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_SOURCES = "sources";
    public static final String EXTRA_DESTINATIONS = "destinations";
    public static final String EXTRA_TARGET = "target";
    public static final String EXTRA_STATUS = "status";

    public static final String MODE_COPY = "copy";
    public static final String MODE_MOVE = "move";
    public static final String MODE_DELETE = "delete";
    public static final String MODE_ZIP_CREATE = "zip_create";
    public static final String MODE_ZIP_EXTRACT = "zip_extract";

    public static final String STATUS_COMPLETED = "completed";
    public static final String STATUS_CANCELLED = "cancelled";
    public static final String STATUS_FAILED = "failed";

    private static final String CHANNEL_ID = "file_operations";
    private static final int NOTIFICATION_ID = 1001;
    private static final AtomicBoolean ACTIVE = new AtomicBoolean(false);

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private ExecutorService executor;
    private NotificationManager notificationManager;
    private volatile long totalBytes = 1L;
    private volatile long doneBytes = 0L;
    private volatile String currentName = "";
    private long lastNotifyTime;

    /**
     * Whether a file task is currently running. Lets a recreated activity
     * restore its operation state after a configuration change.
     */
    public static boolean isRunning() {
        return ACTIVE.get();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        executor = Executors.newSingleThreadExecutor();
        notificationManager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        final String action = intent.getAction();
        if (ACTION_CANCEL.equals(action)) {
            cancelled.set(true);
            currentName = "";
            updateNotification(buildNotification("Cancelling…", -1, true));
            return START_NOT_STICKY;
        }
        if (!ACTION_START.equals(action)) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        final String mode = intent.getStringExtra(EXTRA_MODE);
        if (!running.compareAndSet(false, true)) {
            sendFinished(STATUS_FAILED, mode);
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        ACTIVE.set(true);
        cancelled.set(false);
        final String[] sources = intent.getStringArrayExtra(EXTRA_SOURCES);
        final String[] destinations = intent.getStringArrayExtra(EXTRA_DESTINATIONS);
        final String target = intent.getStringExtra(EXTRA_TARGET);
        final String label = labelFor(mode);
        startForegroundCompat(buildNotification(label + "…", -1, true));
        executor.execute(() -> runTask(mode, sources, destinations, target, label));
        return START_NOT_STICKY;
    }

    private static String labelFor(String mode) {
        if (MODE_DELETE.equals(mode)) return "Deleting";
        if (MODE_MOVE.equals(mode)) return "Moving";
        if (MODE_ZIP_CREATE.equals(mode)) return "Compressing";
        if (MODE_ZIP_EXTRACT.equals(mode)) return "Extracting";
        return "Copying";
    }

    private void runTask(final String mode, final String[] sources,
                         final String[] destinations, final String target,
                         final String label) {
        boolean success = true;
        boolean wasCancelled = false;
        try {
            final FileOperation.ProgressListener listener = new FileOperation.ProgressListener() {
                @Override
                public void onProgress(long bytes) {
                    doneBytes += bytes;
                    publishProgress(label);
                }

                @Override
                public boolean isCancelled() {
                    return cancelled.get();
                }
            };
            if (sources == null || sources.length == 0) {
                success = false;
            } else if (MODE_ZIP_CREATE.equals(mode)) {
                if (target == null) {
                    success = false;
                } else {
                    long total = 0L;
                    final File[] files = new File[sources.length];
                    for (int i = 0; i < sources.length; i++) {
                        files[i] = new File(sources[i]);
                        total += FileOperation.getTotalSize(files[i]);
                    }
                    beginProgress(total, new File(target).getName(), label);
                    success = ZipOperation.create(files, new File(target), listener);
                    if (cancelled.get()) wasCancelled = true;
                }
            } else if (MODE_ZIP_EXTRACT.equals(mode)) {
                if (target == null) {
                    success = false;
                } else {
                    final File zip = new File(sources[0]);
                    final List<ZipOperation.EntryInfo> entries = ZipOperation.listEntries(zip);
                    if (entries == null) {
                        success = false;
                    } else {
                        long total = 0L;
                        for (ZipOperation.EntryInfo entry : entries) total += entry.size;
                        beginProgress(total, zip.getName(), label);
                        success = ZipOperation.extract(zip, new File(target), listener);
                        if (cancelled.get()) wasCancelled = true;
                    }
                }
            } else if (MODE_DELETE.equals(mode)) {
                long total = 0L;
                for (String path : sources) total += FileOperation.getTotalSize(new File(path));
                beginProgress(total, "", label);
                for (String path : sources) {
                    if (cancelled.get()) {
                        wasCancelled = true;
                        break;
                    }
                    final File file = new File(path);
                    currentName = file.getName();
                    publishProgress(label);
                    if (!file.exists()) continue;
                    if (!FileOperation.delete(file, listener)) {
                        if (cancelled.get()) wasCancelled = true;
                        else success = false;
                        break;
                    }
                }
            } else if (destinations == null || destinations.length != sources.length) {
                success = false;
            } else {
                long total = 0L;
                for (String path : sources) total += FileOperation.getTotalSize(new File(path));
                beginProgress(total, "", label);
                final boolean move = MODE_MOVE.equals(mode);
                for (int i = 0; i < sources.length; i++) {
                    if (cancelled.get()) {
                        wasCancelled = true;
                        break;
                    }
                    final File source = new File(sources[i]);
                    final File destination = new File(destinations[i]);
                    currentName = source.getName();
                    publishProgress(label);
                    if (source.isDirectory() && FileOperation.isSameOrDescendant(source, destination)) {
                        success = false;
                        break;
                    }
                    if (destination.exists() && !destination.equals(source)
                            && !FileOperation.delete(destination)) {
                        success = false;
                        break;
                    }
                    final boolean ok = move
                            ? FileOperation.move(source, destination, listener)
                            : FileOperation.copy(source, destination, listener);
                    if (cancelled.get()) {
                        wasCancelled = true;
                        break;
                    }
                    if (!ok) {
                        success = false;
                        break;
                    }
                }
            }
        } catch (RuntimeException e) {
            success = false;
        }
        if (!wasCancelled && cancelled.get()) wasCancelled = true;
        final String status;
        if (wasCancelled) status = STATUS_CANCELLED;
        else if (success) status = STATUS_COMPLETED;
        else status = STATUS_FAILED;
        running.set(false);
        ACTIVE.set(false);
        stopForegroundCompat();
        sendFinished(status, mode);
        stopSelf();
    }

    private void beginProgress(long total, String name, String label) {
        totalBytes = Math.max(1L, total);
        doneBytes = 0L;
        currentName = name == null ? "" : name;
        updateNotification(buildNotification(label + "…", 0, false));
    }

    private void publishProgress(final String label) {
        final long now = SystemClock.elapsedRealtime();
        if (now - lastNotifyTime < 200L && doneBytes < totalBytes) return;
        lastNotifyTime = now;
        final int percent = (int) Math.min(100L,
                Math.max(0L, (doneBytes * 100L) / Math.max(1L, totalBytes)));
        updateNotification(buildNotification(label + "…", percent, false));
    }

    private Notification buildNotification(String title, int percent, boolean indeterminate) {
        final Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        final String text = indeterminate ? "Preparing…"
                : (percent + "%" + (currentName == null || currentName.isEmpty()
                ? "" : " · " + currentName));
        builder.setSmallIcon(R.drawable.ic_folder)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setProgress(100, Math.max(0, percent), indeterminate)
                .setContentIntent(contentPendingIntent());
        builder.addAction(R.drawable.ic_folder, "Cancel", cancelPendingIntent());
        return builder.build();
    }

    private void updateNotification(Notification notification) {
        if (notificationManager == null) return;
        try {
            notificationManager.notify(NOTIFICATION_ID, notification);
        } catch (RuntimeException ignored) {
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26 && notificationManager != null) {
            final NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "File operations", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Progress for file and archive operations");
            channel.setShowBadge(false);
            notificationManager.createNotificationChannel(channel);
        }
    }

    private void startForegroundCompat(Notification notification) {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    @SuppressWarnings("deprecation")
    private void stopForegroundCompat() {
        stopForeground(true);
    }

    private static int pendingIntentFlags() {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return flags;
    }

    private PendingIntent cancelPendingIntent() {
        final Intent intent = new Intent(this, FileTaskService.class).setAction(ACTION_CANCEL);
        return PendingIntent.getService(this, 1, intent, pendingIntentFlags());
    }

    private PendingIntent contentPendingIntent() {
        final Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, 2, intent, pendingIntentFlags());
    }

    private void sendFinished(String status, String mode) {
        final Intent intent = new Intent(ACTION_FINISHED);
        intent.setPackage(getPackageName());
        intent.putExtra(EXTRA_STATUS, status);
        if (mode != null) intent.putExtra(EXTRA_MODE, mode);
        sendBroadcast(intent);
    }

    @Override
    public void onDestroy() {
        cancelled.set(true);
        ACTIVE.set(false);
        if (executor != null) executor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
