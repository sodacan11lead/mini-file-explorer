package com.martinmimigames.simplefileexplorer;

import android.content.Context;
import android.os.Build;
import android.os.Environment;
import mg.utils.notify.ToastHelper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashSet;

public class FileOperation {

    public static File[] getAllStorages(final Context context) {
        final LinkedHashSet<String> paths = new LinkedHashSet<>();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            final File[] dirs = context.getExternalFilesDirs(null);
            if (dirs != null) {
                for (File file : dirs) {
                    if (file == null) continue;
                    final String path = file.getAbsolutePath();
                    final int androidIndex = path.lastIndexOf("/Android/");
                    if (androidIndex > 0) {
                        paths.add(path.substring(0, androidIndex));
                    } else if (path.length() > 0) {
                        paths.add(path);
                    }
                }
            }
        } else {
            final File primary = Environment.getExternalStorageDirectory();
            if (primary != null) {
                paths.add(primary.getAbsolutePath());
            }
            final String secondary = System.getenv("SECONDARY_STORAGE");
            if (secondary != null) {
                // SECONDARY_STORAGE may be a colon separated list of paths
                for (String entry : secondary.split(":")) {
                    if (entry != null && entry.length() > 0) {
                        paths.add(entry);
                    }
                }
            }
        }

        // Fallback for devices where getExternalFilesDirs() returns nothing
        if (paths.isEmpty()) {
            final File primary = Environment.getExternalStorageDirectory();
            if (primary != null) {
                paths.add(primary.getAbsolutePath());
            }
        }

        final ArrayList<File> result = new ArrayList<>(paths.size());
        for (String path : paths) {
            result.add(new File(path).getAbsoluteFile());
        }
        return result.toArray(new File[0]);
    }

    /**
     * Returns true when {@code file} is {@code ancestor} itself or is located
     * inside the {@code ancestor} directory.
     */
    private static boolean isSameOrDescendant(final File ancestor, final File file) {
        String ancestorPath;
        String filePath;
        try {
            ancestorPath = ancestor.getCanonicalPath();
            filePath = file.getCanonicalPath();
        } catch (IOException | SecurityException e) {
            ancestorPath = ancestor.getAbsolutePath();
            filePath = file.getAbsolutePath();
        }
        if (filePath.equals(ancestorPath)) return true;
        final String prefix = ancestorPath.endsWith(File.separator)
                ? ancestorPath
                : ancestorPath + File.separator;
        return filePath.startsWith(prefix);
    }

    private static File getCopyFile(final File dst) {
        final File parent = dst.getParentFile();
        final String copyName = getMiddleName(dst) + "(copy)" + getNameExtension(dst);
        return parent == null ? new File(copyName) : new File(parent, copyName);
    }

    private static boolean renameTo(final File src, final File dst) {
        try {
            return src.renameTo(dst);
        } catch (SecurityException e) {
            return false;
        }
    }

    /**
     * Renames a file or directory. Unlike {@link #move(File, File)} this never
     * invents a "(copy)" name when the destination already exists.
     */
    public static boolean rename(final File src, final File dst) {
        if (src == null || dst == null) return false;
        if (src.equals(dst)) return true;
        if (!src.exists() || dst.exists()) return false;
        if (src.isDirectory() && isSameOrDescendant(src, dst)) return false;

        if (renameTo(src, dst)) return true;

        // fall back to copy + delete when renameTo is not supported
        if (copy(src, dst)) {
            if (delete(src)) return true;
            delete(dst);
        }
        return false;
    }

    public static boolean move(final File src, final File dst) {
        if (src == null || dst == null) return false;
        if (dst.equals(src)) return true;

        if (src.isDirectory() && isSameOrDescendant(src, dst))
            return false;

        // add (copy) to back of file/folder name to avoid overwrite
        if (dst.exists())
            return move(src, getCopyFile(dst));

        if (!src.exists())
            return false;

        if (renameTo(src, dst)) return true;

        // if move logic didn't work, try copy & delete
        if (copy(src, dst)) {
            if (delete(src)) return true;
            delete(dst);
        }
        return false;
    }

    public static boolean copy(final File src, final File dst) {
        if (src == null || dst == null) return false;
        if (!src.exists()) return false;

        if (src.isDirectory() && isSameOrDescendant(src, dst))
            return false;

        // add (copy) to back of file/folder name to avoid overwrite
        if (dst.exists())
            return copy(src, getCopyFile(dst));

        // open & walk directory to copy data
        if (src.isDirectory()) {
            // create required folder to copy to
            if (!dst.mkdir())
                return false;

            final File[] children = src.listFiles();
            if (children == null) {
                delete(dst);
                return false;
            }

            // copy each item in directory
            for (File file : children) {
                if (!copy(file, new File(dst.getPath(), file.getName()))) {
                    // do not leave a half-copied directory behind
                    delete(dst);
                    return false;
                }
            }
            return true;
        }

        // copy data inside file
        if (src.isFile()) {
            try (InputStream in = new FileInputStream(src);
                 OutputStream out = new FileOutputStream(dst)) {
                final byte[] buffer = new byte[16 * 1024];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
            } catch (IOException | SecurityException e) {
                // clean up a partially written file
                delete(dst);
                return false;
            }
            // best effort to preserve the modification time
            try {
                dst.setLastModified(src.lastModified());
            } catch (SecurityException ignored) {
            }
            return true;
        }
        return false;
    }

    private static String getMiddleName(final File file) {
        final int lastDot = file.getName().lastIndexOf('.');
        if (lastDot > 0) {
            return file.getName().substring(0, lastDot);
        }
        return file.getName();
    }

    private static String getNameExtension(final File file) {
        final int lastDot = file.getName().lastIndexOf('.');
        if (lastDot > 0) {
            return file.getName().substring(lastDot);
        }
        return "";
    }

    public static boolean delete(final File file) {
        if (file == null) return false;
        try {
            if (file.isDirectory()) {
                final File[] children = file.listFiles();
                if (children == null)
                    return false;
                boolean success = true;
                for (File subFile : children) {
                    if (!delete(subFile)) success = false;
                }
                return success && file.delete();
            } else if (file.isFile()) {
                return file.delete();
            }
        } catch (SecurityException ignored) {
            // cannot be deleted
        }
        return false;
    }

    public static String getReadableMemorySize(long size) {
        if (size <= 1000L) {
            return size + " B";
        }
        String unit = "B";
        final String[] units = {"KB", "MB", "GB", "TB", "PB"};
        size = size * 100;
        for (int unitJump = 0; size >= 100000 && unitJump < units.length; unitJump++) {
            size = size / 1000L;
            unit = units[unitJump];
        }
        float sizeWithPoint = size / 100f;
        return sizeWithPoint + " " + unit;
    }

    /**
     * Calculates the MD5 of a file.
     * @param context the activity context
     * @param file the file to calculate the md5 for
     * @return a 32 character lowercase hex string, or null if interrupted/error
     */
    public static String getMD5(Context context, File file) {
        try (FileInputStream inputStream = new FileInputStream(file)) {
            var digest = MessageDigest.getInstance("MD5");
            var buffer = new byte[16 * 1024];
            int readSize;
            while ((readSize = inputStream.read(buffer)) != -1) {
                digest.update(buffer, 0, readSize);
                if (Thread.currentThread().isInterrupted()) return null;
            }
            if (Thread.currentThread().isInterrupted()) return null;
            final byte[] bytes = digest.digest();
            final StringBuilder hex = new StringBuilder(32);
            for (byte b : bytes) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            ToastHelper.showShort(context, "MD5 is not available on this device");
        } catch (FileNotFoundException e) {
            // should not happen,
            // file must exist before invoking this method
        } catch (IOException ignored) {
            // should not happen
        }
        return null;
    }
}
