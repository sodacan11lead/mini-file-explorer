package com.martinmimigames.simplefileexplorer;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Small native thumbnail loader for images and videos.
 *
 * Uses only framework APIs (BitmapFactory, MediaMetadataRetriever) so the app
 * keeps its zero dependency policy. Thumbnails are cached in a bounded LRU
 * memory cache and in the app cache directory (cacheDir/thumbs).
 */
public final class ThumbnailLoader {

    public interface Callback {
        /**
         * Called on the main thread. {@code bitmap} is null when no thumbnail
         * could be generated (the caller should keep its fallback icon).
         */
        void onThumbnail(Bitmap bitmap);
    }

    private static final String CACHE_VERSION = "v1";
    private static final long MAX_MEMORY_BYTES = 6L * 1024L * 1024L;
    private static final long MAX_DISK_BYTES = 32L * 1024L * 1024L;

    private static final Object INSTANCE_LOCK = new Object();
    private static volatile ThumbnailLoader instance;

    private final Handler mainHandler;
    private final ExecutorService executor;
    private final File cacheDir;

    private final Object memoryLock = new Object();
    private final LinkedHashMap<String, Bitmap> memoryCache;
    private long memoryBytes;

    private final Object diskLock = new Object();
    private final AtomicLong diskEstimate = new AtomicLong(0L);
    private boolean diskEstimateReady;

    public static ThumbnailLoader get(Context context) {
        ThumbnailLoader local = instance;
        if (local == null) {
            synchronized (INSTANCE_LOCK) {
                local = instance;
                if (local == null) {
                    final Context app = context.getApplicationContext();
                    local = new ThumbnailLoader(app != null ? app : context);
                    instance = local;
                }
            }
        }
        return local;
    }

    private ThumbnailLoader(Context context) {
        mainHandler = new Handler(Looper.getMainLooper());
        memoryCache = new LinkedHashMap<>(16, 0.75f, true);

        final AtomicInteger threadCount = new AtomicInteger(0);
        final ThreadFactory threadFactory = runnable -> {
            final Thread thread = new Thread(runnable, "thumb-" + threadCount.incrementAndGet());
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            return thread;
        };
        final ThreadPoolExecutor pool = new ThreadPoolExecutor(
                2, 2, 30L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), threadFactory);
        pool.allowCoreThreadTimeOut(true);
        executor = pool;

        File dir = null;
        try {
            final File base = context.getCacheDir();
            if (base != null) dir = new File(base, "thumbs");
        } catch (RuntimeException ignored) {
        }
        cacheDir = dir;
    }

    /**
     * Rounds the requested pixel size up to a small bucket (multiples of 32)
     * so the disk cache is shared across similar layouts.
     */
    public static int bucketSize(int px) {
        final int stepped = Math.max(64, ((px + 31) / 32) * 32);
        return Math.min(stepped, 512);
    }

    /**
     * Requests a square thumbnail. The callback is always delivered on the
     * main thread unless the returned Future is cancelled.
     *
     * @return the pending Future, or null when the thumbnail was served from
     * the in-memory cache (the callback is still posted to the main thread).
     */
    public Future<?> load(final File file, final int targetPx, final Callback callback) {
        final int bucket = bucketSize(targetPx);
        final String key = cacheKey(file, bucket);

        final Bitmap cached = getFromMemory(key);
        if (cached != null) {
            mainHandler.post(() -> callback.onThumbnail(cached));
            return null;
        }

        return executor.submit(() -> {
            if (Thread.currentThread().isInterrupted()) return;
            Bitmap result = readFromDisk(key);
            if (result == null) {
                if (Thread.currentThread().isInterrupted()) return;
                result = decode(file, bucket);
                if (result != null) writeToDisk(key, result);
            }
            if (result != null) putInMemory(key, result);
            if (Thread.currentThread().isInterrupted()) return;
            final Bitmap ready = result;
            mainHandler.post(() -> callback.onThumbnail(ready));
        });
    }

    /**
     * Drops the in-memory cache. Displayed bitmaps stay alive until their
     * ImageViews are cleared or garbage collected.
     */
    public void trimMemory() {
        synchronized (memoryLock) {
            memoryCache.clear();
            memoryBytes = 0L;
        }
    }

    /**
     * Removes cached thumbnail files from the app cache directory and clears
     * the in-memory cache.
     */
    public void clearDiskCache() {
        trimMemory();
        executor.execute(() -> {
            synchronized (diskLock) {
                if (cacheDir != null) {
                    final File[] files = cacheDir.listFiles();
                    if (files != null) {
                        for (File file : files) FileOperation.delete(file);
                    }
                }
                diskEstimate.set(0L);
                diskEstimateReady = true;
            }
        });
    }

    // ---------------------------------------------------------------------
    // Memory cache
    // ---------------------------------------------------------------------

    private static long bitmapBytes(Bitmap bitmap) {
        if (Build.VERSION.SDK_INT >= 12) return bitmap.getByteCount();
        return (long) bitmap.getRowBytes() * bitmap.getHeight();
    }

    private Bitmap getFromMemory(String key) {
        synchronized (memoryLock) {
            return memoryCache.get(key);
        }
    }

    private void putInMemory(String key, Bitmap bitmap) {
        synchronized (memoryLock) {
            final Bitmap previous = memoryCache.put(key, bitmap);
            if (previous != null && previous != bitmap) memoryBytes -= bitmapBytes(previous);
            memoryBytes += bitmapBytes(bitmap);
            final Iterator<Map.Entry<String, Bitmap>> iterator = memoryCache.entrySet().iterator();
            while (memoryBytes > MAX_MEMORY_BYTES && iterator.hasNext()) {
                final Map.Entry<String, Bitmap> entry = iterator.next();
                memoryBytes -= bitmapBytes(entry.getValue());
                iterator.remove();
            }
            if (memoryBytes < 0L) memoryBytes = 0L;
        }
    }

    // ---------------------------------------------------------------------
    // Keys and disk cache
    // ---------------------------------------------------------------------

    private static String cacheKey(File file, int bucket) {
        final String raw = CACHE_VERSION + '|' + file.getAbsolutePath() + '|'
                + file.length() + '|' + file.lastModified() + '|' + bucket;
        try {
            final MessageDigest digest = MessageDigest.getInstance("MD5");
            final byte[] bytes = digest.digest(raw.getBytes("UTF-8"));
            final StringBuilder hex = new StringBuilder(32);
            for (byte b : bytes) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException | IOException e) {
            return Integer.toHexString(raw.hashCode());
        }
    }

    private File cacheFile(String key) {
        return cacheDir == null ? null : new File(cacheDir, key + ".jpg");
    }

    private Bitmap readFromDisk(String key) {
        final File file = cacheFile(key);
        if (file == null) return null;
        try {
            if (!file.isFile()) return null;
            final BitmapFactory.Options options = new BitmapFactory.Options();
            options.inPreferredConfig = Bitmap.Config.RGB_565;
            final Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            if (bitmap == null) {
                final long length = file.length();
                if (file.delete()) adjustDiskEstimate(-length);
                return null;
            }
            file.setLastModified(System.currentTimeMillis());
            return bitmap;
        } catch (OutOfMemoryError | RuntimeException e) {
            return null;
        }
    }

    private void writeToDisk(String key, Bitmap bitmap) {
        if (cacheDir == null) return;
        File tmp = null;
        try {
            if (!cacheDir.isDirectory() && !cacheDir.mkdirs()) return;
            final File target = new File(cacheDir, key + ".jpg");
            tmp = new File(cacheDir, key + ".tmp");
            final FileOutputStream out = new FileOutputStream(tmp);
            try {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)) return;
            } finally {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
            if (!tmp.renameTo(target)) {
                if (target.exists()) target.delete();
                if (!tmp.renameTo(target)) return;
            }
            tmp = null;
            recordDiskWrite(Math.max(0L, target.length()));
        } catch (IOException | RuntimeException ignored) {
        } finally {
            if (tmp != null) {
                try {
                    tmp.delete();
                } catch (RuntimeException ignored) {
                }
            }
        }
    }

    private void adjustDiskEstimate(long delta) {
        synchronized (diskLock) {
            if (diskEstimateReady) {
                final long value = diskEstimate.addAndGet(delta);
                if (value < 0L) diskEstimate.set(0L);
            }
        }
    }

    private void recordDiskWrite(long bytes) {
        synchronized (diskLock) {
            if (!diskEstimateReady) scanDiskCacheLocked();
            diskEstimate.addAndGet(bytes);
        }
        if (diskEstimate.get() > MAX_DISK_BYTES) trimDiskCache();
    }

    private void scanDiskCacheLocked() {
        long total = 0L;
        final File[] files = cacheDir == null ? null : cacheDir.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isFile() && !file.getName().endsWith(".tmp")) total += file.length();
            }
        }
        diskEstimate.set(total);
        diskEstimateReady = true;
    }

    private void trimDiskCache() {
        synchronized (diskLock) {
            if (cacheDir == null) return;
            final File[] files = cacheDir.listFiles();
            if (files == null) return;
            final ArrayList<File> entries = new ArrayList<>(files.length);
            long total = 0L;
            for (File file : files) {
                if (!file.isFile()) continue;
                if (file.getName().endsWith(".tmp")) {
                    file.delete();
                    continue;
                }
                entries.add(file);
                total += file.length();
            }
            if (total > MAX_DISK_BYTES) {
                Collections.sort(entries, (a, b) -> {
                    final long ma = a.lastModified();
                    final long mb = b.lastModified();
                    return ma < mb ? -1 : (ma > mb ? 1 : 0);
                });
                final long target = MAX_DISK_BYTES * 3L / 4L;
                for (File file : entries) {
                    if (total <= target) break;
                    final long length = file.length();
                    if (file.delete()) total -= length;
                }
            }
            diskEstimate.set(total);
            diskEstimateReady = true;
        }
    }

    // ---------------------------------------------------------------------
    // Decoding
    // ---------------------------------------------------------------------

    private Bitmap decode(File file, int bucket) {
        final String type = FileProvider.getFileType(file);
        try {
            if (type.startsWith("image/")) return decodeImage(file, bucket);
            if (type.startsWith("video/")) return decodeVideo(file, bucket);
        } catch (OutOfMemoryError e) {
            trimMemory();
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    private static Bitmap decodeImage(File file, int bucket) {
        final String path = file.getAbsolutePath();
        final BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        final int width = bounds.outWidth;
        final int height = bounds.outHeight;
        if (width <= 0 || height <= 0) return null;

        int sample = 1;
        final int minSide = Math.min(width, height);
        while (minSide / (sample * 2) >= bucket) sample *= 2;

        final BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap decoded = BitmapFactory.decodeFile(path, options);
        if (decoded == null) return null;

        decoded = applyExifOrientation(file, decoded);
        return centerCropSquare(decoded, bucket, true);
    }

    private static Bitmap decodeVideo(File file, int bucket) {
        // MediaMetadataRetriever was added in API 10 (Gingerbread MR1).
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.GINGERBREAD_MR1) return null;
        final MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        Bitmap frame = null;
        try {
            retriever.setDataSource(file.getAbsolutePath());
            long timeUs = 0L;
            try {
                final String duration = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (duration != null) {
                    final long ms = Long.parseLong(duration);
                    if (ms > 2000L) timeUs = 1000000L;
                    else if (ms > 0L) timeUs = (ms * 1000L) / 3L;
                }
            } catch (RuntimeException ignored) {
            }
            if (Build.VERSION.SDK_INT >= 27) {
                frame = retriever.getScaledFrameAtTime(timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC, bucket * 2, bucket * 2);
            } else {
                frame = retriever.getFrameAtTime(timeUs);
            }
        } catch (RuntimeException e) {
            frame = null;
        } finally {
            try {
                retriever.release();
            } catch (IOException | RuntimeException ignored) {
            }
        }
        if (frame == null) return null;
        return centerCropSquare(frame, bucket, true);
    }

    /**
     * Crops the center square of {@code source} and scales it to size x size.
     * Recycles the source when it is no longer needed.
     */
    private static Bitmap centerCropSquare(Bitmap source, int size, boolean recycleSource) {
        final int width = source.getWidth();
        final int height = source.getHeight();
        final int side = Math.min(width, height);
        if (side <= 0) return null;
        final int x = (width - side) / 2;
        final int y = (height - side) / 2;
        final Matrix matrix = new Matrix();
        final float scale = (float) size / (float) side;
        matrix.postScale(scale, scale);
        final Bitmap result = Bitmap.createBitmap(source, x, y, side, side, matrix, true);
        if (recycleSource && result != source) source.recycle();
        return result;
    }

    private static Bitmap applyExifOrientation(File file, Bitmap bitmap) {
        // android.media.ExifInterface was added in API 5 (Eclair).
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.ECLAIR) return bitmap;
        int orientation;
        try {
            final ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (IOException | RuntimeException e) {
            return bitmap;
        }
        if (orientation == ExifInterface.ORIENTATION_NORMAL
                || orientation == ExifInterface.ORIENTATION_UNDEFINED) return bitmap;
        final Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f);
            case ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f);
            case ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f);
            case ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f);
                matrix.postScale(-1f, 1f);
            }
            case ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f);
            case ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f);
                matrix.postScale(-1f, 1f);
            }
            case ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f);
            default -> {
                return bitmap;
            }
        }
        try {
            final Bitmap rotated = Bitmap.createBitmap(
                    bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
            if (rotated != bitmap) bitmap.recycle();
            return rotated;
        } catch (OutOfMemoryError | RuntimeException e) {
            return bitmap;
        }
    }
}
