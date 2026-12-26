package com.martinmimigames.simplefileexplorer;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Native ZIP helpers built only on java.util.zip.
 */
public final class ZipOperation {
    private static final int BUFFER_SIZE = 16 * 1024;

    private ZipOperation() {
    }

    /**
     * Metadata of one entry inside an archive, used to browse ZIP contents.
     */
    public static final class EntryInfo {
        public final String name;
        public final long size;
        public final boolean directory;

        EntryInfo(String name, long size, boolean directory) {
            this.name = name;
            this.size = size;
            this.directory = directory;
        }
    }

    /**
     * Lists the entries of {@code zip} without extracting anything. Returns
     * null when the archive cannot be read.
     */
    public static List<EntryInfo> listEntries(File zip) {
        if (zip == null || !zip.isFile()) return null;
        ZipFile zipFile = null;
        try {
            zipFile = new ZipFile(zip);
            final ArrayList<EntryInfo> entries = new ArrayList<>();
            final Enumeration<? extends ZipEntry> enumeration = zipFile.entries();
            while (enumeration.hasMoreElements()) {
                final ZipEntry entry = enumeration.nextElement();
                final String name = entry.getName();
                if (name == null || name.isEmpty()) continue;
                final long size = entry.getSize() > 0L ? entry.getSize() : 0L;
                entries.add(new EntryInfo(name, size, entry.isDirectory()));
            }
            return entries;
        } catch (IOException | RuntimeException e) {
            return null;
        } finally {
            if (zipFile != null) {
                try {
                    zipFile.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    public static boolean isZip(File file) {
        return file != null && file.isFile()
                && file.getName().toLowerCase(Locale.ENGLISH).endsWith(".zip");
    }

    /**
     * Extracts {@code zip} into the new folder {@code destDir}. Entries that
     * would escape the destination folder are rejected.
     */
    public static boolean extract(File zip, File destDir) {
        return extract(zip, destDir, null);
    }

    /**
     * Extracts {@code zip} into {@code destDir} reporting progress through
     * {@code listener} and stopping early when it is cancelled.
     */
    public static boolean extract(File zip, File destDir,
                                  FileOperation.ProgressListener listener) {
        if (zip == null || destDir == null) return false;
        if (!zip.isFile() || destDir.exists()) return false;
        if (isCancelled(listener)) return false;
        if (!destDir.mkdirs()) return false;

        ZipFile zipFile = null;
        boolean success = false;
        try {
            final String rootPath = destDir.getCanonicalPath();
            final String rootPrefix = rootPath.endsWith(File.separator)
                    ? rootPath : rootPath + File.separator;
            zipFile = new ZipFile(zip);
            final Enumeration<? extends ZipEntry> entries = zipFile.entries();
            while (entries.hasMoreElements()) {
                if (isCancelled(listener)) return false;
                final ZipEntry entry = entries.nextElement();
                final String entryName = entry.getName();
                if (entryName == null || entryName.isEmpty()) continue;
                final File out = new File(destDir, entryName);
                final String outPath = out.getCanonicalPath();
                if (!outPath.equals(rootPath) && !outPath.startsWith(rootPrefix)) {
                    // zip-slip attempt: refuse the whole archive
                    return false;
                }
                if (entry.isDirectory()) {
                    if (!out.isDirectory() && !out.mkdirs()) return false;
                    continue;
                }
                final File parent = out.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return false;
                InputStream in = null;
                OutputStream output = null;
                try {
                    in = new BufferedInputStream(zipFile.getInputStream(entry));
                    output = new BufferedOutputStream(new FileOutputStream(out));
                    copy(in, output, listener);
                } finally {
                    closeQuietly(in);
                    closeQuietly(output);
                }
                if (isCancelled(listener)) return false;
                if (entry.getTime() > 0L) {
                    try {
                        out.setLastModified(entry.getTime());
                    } catch (SecurityException ignored) {
                    }
                }
            }
            success = true;
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        } finally {
            if (zipFile != null) {
                try {
                    zipFile.close();
                } catch (IOException ignored) {
                }
            }
            if (!success) FileOperation.delete(destDir);
        }
    }

    /**
     * Creates a ZIP archive at {@code target} containing the given sources
     * (files and/or directories). The archive is written to a temporary file
     * first and then renamed.
     */
    public static boolean create(File[] sources, File target) {
        return create(sources, target, null);
    }

    /**
     * Creates a ZIP archive reporting processed bytes through
     * {@code listener} and stopping early when it is cancelled.
     */
    public static boolean create(File[] sources, File target,
                                 FileOperation.ProgressListener listener) {
        if (sources == null || sources.length == 0 || target == null) return false;
        final File parent = target.getParentFile();
        if (parent == null || !parent.isDirectory() || target.exists()) return false;
        if (isCancelled(listener)) return false;

        final File temp = new File(parent, target.getName() + ".tmp");
        if (temp.exists()) FileOperation.delete(temp);
        ZipOutputStream zip = null;
        boolean success = false;
        try {
            zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(temp)));
            for (File source : sources) {
                if (source == null || isCancelled(listener)) return false;
                if (!add(zip, source, source.getName(), listener)) return false;
            }
            zip.finish();
            closeQuietly(zip);
            zip = null;
            if (isCancelled(listener)) return false;
            if (!temp.renameTo(target)) return false;
            success = true;
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        } finally {
            if (zip != null) closeQuietly(zip);
            if (!success) {
                try {
                    temp.delete();
                } catch (RuntimeException ignored) {
                }
            }
        }
    }

    private static boolean add(ZipOutputStream zip, File source, String entryName,
                               FileOperation.ProgressListener listener) throws IOException {
        if (isCancelled(listener)) return false;
        if (!source.exists()) return false;
        final String normalized = entryName.replace(File.separatorChar, '/');
        if (source.isDirectory()) {
            final String dirName = normalized.endsWith("/") ? normalized : normalized + "/";
            final ZipEntry dirEntry = new ZipEntry(dirName);
            dirEntry.setTime(source.lastModified());
            zip.putNextEntry(dirEntry);
            zip.closeEntry();
            final File[] children = source.listFiles();
            if (children == null) return false;
            for (File child : children) {
                if (isCancelled(listener)
                        || !add(zip, child, dirName + child.getName(), listener)) return false;
            }
            return true;
        }
        if (source.isFile()) {
            final ZipEntry entry = new ZipEntry(normalized);
            final long modified = source.lastModified();
            if (modified > 0L) entry.setTime(modified);
            zip.putNextEntry(entry);
            InputStream in = null;
            try {
                in = new BufferedInputStream(new FileInputStream(source));
                final byte[] buffer = new byte[BUFFER_SIZE];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    if (isCancelled(listener)) return false;
                    zip.write(buffer, 0, read);
                    if (listener != null) listener.onProgress(read);
                }
            } finally {
                closeQuietly(in);
            }
            zip.closeEntry();
            return true;
        }
        return false;
    }

    private static void copy(InputStream in, OutputStream out,
                             FileOperation.ProgressListener listener) throws IOException {
        final byte[] buffer = new byte[BUFFER_SIZE];
        int read;
        while ((read = in.read(buffer)) != -1) {
            if (isCancelled(listener)) throw new IOException("Cancelled");
            out.write(buffer, 0, read);
            if (listener != null) listener.onProgress(read);
        }
    }

    private static boolean isCancelled(FileOperation.ProgressListener listener) {
        return listener != null && listener.isCancelled();
    }

    private static void closeQuietly(Closeable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (IOException ignored) {
        }
    }
}
