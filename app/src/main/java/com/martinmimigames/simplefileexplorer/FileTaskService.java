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
    public static final String EXTRA_STATUS = "status";

    public static final String MODE_COPY = "copy";
    public static final String MODE_MOVE = "move";
    public static final String MODE_DELETE = "delete";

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
        if (!running.compareAndSet(false, true)) {
            sendFinished(STATUS_FAILED);
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        ACTIVE.set(true);
        cancelled.set(false);
        final String mode = intent.getStringExtra(EXTRA_MODE);
        final String[] sources = intent.getStringArrayExtra(EXTRA_SOURCES);
        final String[] destinations = intent.getStringArrayExtra(EXTRA_DESTINATIONS);
        final String label = MODE_DELETE.equals(mode) ? "Deleting"
                : (MODE_MOVE.equals(mode) ? "Moving" : "Copying");
        startForegroundCompat(buildNotification(label + "…", -1, true));
        executor.execute(() -> runTask(mode, sources, destinations, label));
        return START_NOT_STICKY;
    }

    private void runTask(final String mode, final String[] sources,
                         final String[] destinations, final String label) {
        boolean success = true;
        boolean wasCancelled = false;
        try {
            if (sources == null || sources.length == 0
                    || (!MODE_DELETE.equals(mode)
                    && (destinations == null || destinations.length != sources.length))) {
                success = false;
            } else {
                long total = 0L;
                for (String path : sources) {
                    if (cancelled.get()) break;
                    total += FileOperation.getTotalSize(new File(path));
                }
                totalBytes = Math.max(1L, total);
                doneBytes = 0L;
                currentName = "";
                updateNotification(buildNotification(label + "…", 0, false));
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
                if (MODE_DELETE.equals(mode)) {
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
                } else {
                    final boolean move = MODE_MOVE.equals(mode);
                    for (int i = 0; i < sources.length; i++) {
                        if (cancelled.get()) {
                            wasCancelled = true;
                            break;
                        }
                        final File source = new File(sources[i]);
                        final File target = new File(destinations[i]);
                        currentName = source.getName();
                        publishProgress(label);
                        if (source.isDirectory() && FileOperation.isSameOrDescendant(source, target)) {
                            success = false;
                            break;
                        }
                        if (target.exists() && !target.equals(source)
                                && !FileOperation.delete(target)) {
                            success = false;
                            break;
                        }
                        final boolean ok = move
                                ? FileOperation.move(source, target, listener)
                                : FileOperation.copy(source, target, listener);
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
        sendFinished(status);
        stopSelf();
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
            channel.setDescription("Progress for copy, move and delete operations");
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

    private void sendFinished(String status) {
        final Intent intent = new Intent(ACTION_FINISHED);
        intent.setPackage(getPackageName());
        intent.putExtra(EXTRA_STATUS, status);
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
