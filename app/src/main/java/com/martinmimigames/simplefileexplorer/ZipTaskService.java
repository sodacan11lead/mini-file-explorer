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
 * Foreground service that creates or extracts ZIP archives with a native
 * progress notification and a Cancel action. Started only on API 11+; older
 * devices run the same operation directly from the activity.
 */
public final class ZipTaskService extends Service {

    public static final String ACTION_START =
            "com.martinmimigames.simplefileexplorer.action.START_ZIP_TASK";
    public static final String ACTION_CANCEL =
            "com.martinmimigames.simplefileexplorer.action.CANCEL_ZIP_TASK";
    public static final String ACTION_FINISHED =
            "com.martinmimigames.simplefileexplorer.action.ZIP_TASK_FINISHED";

    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_SOURCES = "sources";
    public static final String EXTRA_TARGET = "target";
    public static final String EXTRA_STATUS = "status";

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

    /** Whether a ZIP task is currently running (used after recreation). */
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
        final String target = intent.getStringExtra(EXTRA_TARGET);
        final String label = MODE_ZIP_CREATE.equals(mode) ? "Compressing" : "Extracting";
        startForegroundCompat(buildNotification(label + "…", -1, true));
        executor.execute(() -> runTask(mode, sources, target, label));
        return START_NOT_STICKY;
    }

    private void runTask(final String mode, final String[] sources,
                         final String target, final String label) {
        boolean success = true;
        boolean wasCancelled = false;
        try {
            final ZipOperation.ProgressListener listener = new ZipOperation.ProgressListener() {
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
            if (sources == null || sources.length == 0 || target == null) {
                success = false;
            } else if (MODE_ZIP_CREATE.equals(mode)) {
                long total = 0L;
                final File[] files = new File[sources.length];
                for (int i = 0; i < sources.length; i++) {
                    files[i] = new File(sources[i]);
                    total += getTotalSize(files[i]);
                }
                final File targetFile = new File(target);
                beginProgress(total, targetFile.getName(), label);
                success = ZipOperation.create(files, targetFile, listener);
                if (cancelled.get()) wasCancelled = true;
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

    private static long getTotalSize(File file) {
        if (file == null) return 0L;
        try {
            if (file.isDirectory()) {
                final File[] children = file.listFiles();
                long total = 0L;
                if (children != null) {
                    for (File child : children) total += getTotalSize(child);
                }
                return total;
            }
            if (file.isFile()) return Math.max(0L, file.length());
        } catch (SecurityException ignored) {
        }
        return 0L;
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
        builder.setSmallIcon(R.drawable.folder)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, Math.max(0, percent), indeterminate)
                .setContentIntent(contentPendingIntent());
        if (Build.VERSION.SDK_INT >= 17) {
            builder.setShowWhen(false);
        }
        if (Build.VERSION.SDK_INT >= 16) {
            builder.addAction(R.drawable.folder, "Cancel", cancelPendingIntent());
        }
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
            channel.setDescription("Progress for ZIP operations");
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
        final Intent intent = new Intent(this, ZipTaskService.class).setAction(ACTION_CANCEL);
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
