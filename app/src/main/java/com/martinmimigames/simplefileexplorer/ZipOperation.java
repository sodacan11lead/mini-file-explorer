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
import java.util.Enumeration;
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

    public static boolean isZip(File file) {
        return file != null && file.isFile()
                && file.getName().toLowerCase(Locale.ENGLISH).endsWith(".zip");
    }

    /**
     * Extracts {@code zip} into the new folder {@code destDir}. Entries that
     * would escape the destination folder are rejected.
     */
    public static boolean extract(File zip, File destDir) {
        if (zip == null || destDir == null) return false;
        if (!zip.isFile() || destDir.exists()) return false;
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
                if (Thread.currentThread().isInterrupted()) return false;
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
                    copy(in, output);
                } finally {
                    closeQuietly(in);
                    closeQuietly(output);
                }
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
        if (sources == null || sources.length == 0 || target == null) return false;
        final File parent = target.getParentFile();
        if (parent == null || !parent.isDirectory() || target.exists()) return false;

        final File temp = new File(parent, target.getName() + ".tmp");
        if (temp.exists()) FileOperation.delete(temp);
        ZipOutputStream zip = null;
        boolean success = false;
        try {
            zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(temp)));
            for (File source : sources) {
                if (source == null) return false;
                if (!add(zip, source, source.getName())) return false;
            }
            zip.finish();
            closeQuietly(zip);
            zip = null;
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

    private static boolean add(ZipOutputStream zip, File source, String entryName)
            throws IOException {
        if (Thread.currentThread().isInterrupted()) return false;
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
                if (!add(zip, child, dirName + child.getName())) return false;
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
                    if (Thread.currentThread().isInterrupted()) return false;
                    zip.write(buffer, 0, read);
                }
            } finally {
                closeQuietly(in);
            }
            zip.closeEntry();
            return true;
        }
        return false;
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        final byte[] buffer = new byte[BUFFER_SIZE];
        int read;
        while ((read = in.read(buffer)) != -1) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("Interrupted");
            out.write(buffer, 0, read);
        }
    }

    private static void closeQuietly(Closeable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (IOException ignored) {
        }
    }
}
