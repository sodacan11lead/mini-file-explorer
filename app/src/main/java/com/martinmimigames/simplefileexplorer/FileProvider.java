package com.martinmimigames.simplefileexplorer;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.SparseArray;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.Locale;
import java.util.Random;

public class FileProvider extends ContentProvider {

    private static final String SCHEME = "content://";
    private static final String AUTHORITY = "com.martinmimigames.simplefileexplorer.FileProvider";
    private static final String DEFAULT_MIME_TYPE = "application/octet-stream";

    private static final SparseArray<FileNameRecord> database = new SparseArray<>();
    private static final Random random = new Random();

    public static File uriToFile(Uri uri) {
        // Example: content://com.martinmimigames.simplefileexplorer.FileProvider/1322120057/%23empty.txt
        if (uri == null) return null;
        final String encodedPath = uri.getEncodedPath();
        if (encodedPath == null) return null;
        final String[] paths = encodedPath.split("/"); // gets raw path
        if (paths.length < 3) return null;

        final int key;
        try {
            key = Integer.parseInt(paths[1]);
        } catch (NumberFormatException e) {
            return null;
        }

        final FileNameRecord data;
        synchronized (database) {
            data = database.get(key);
        }
        if (data == null)
            return null;
        return data.name.equals(paths[2]) ? data.file : null;
    }

    public static Uri fileToUri(File file) {
        if (file == null) return null;
        final String encodedName = Uri.encode(file.getName());
        final int key;
        synchronized (database) {
            do {
                key = random.nextInt();
            } while (database.get(key) != null);
            final FileNameRecord data = new FileNameRecord();
            // encode as url due to Uri being based on url
            data.name = encodedName;
            data.file = file;
            database.put(key, data);
        }
        return Uri.parse(SCHEME + AUTHORITY + "/" + key + "/" + encodedName);
    }

    public static String getFileType(File file) {
        if (file != null) {
            final String name = file.getName();
            final int lastDot = name.lastIndexOf('.');
            if (lastDot >= 0 && lastDot < name.length() - 1) {
                final String extension = name.substring(lastDot + 1).toLowerCase(Locale.ENGLISH);
                final String mime = MimeTypeMap
                        .getSingleton()
                        .getMimeTypeFromExtension(extension);
                if (mime != null) return mime;
            }
        }
        return DEFAULT_MIME_TYPE;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        if (projection == null) {
            projection = new String[]{
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATA,
                    MediaStore.MediaColumns.DATE_MODIFIED,
            };
        }

        final File file = uriToFile(uri);
        if (file == null)
            return new MatrixCursor(projection, 0);

        final Object[] row = new Object[projection.length];
        for (int i = 0; i < projection.length; i++) {
            final String column = projection[i];
            if (MediaStore.MediaColumns.DISPLAY_NAME.equals(column)) {
                row[i] = file.getName();
            } else if (MediaStore.MediaColumns.SIZE.equals(column)) {
                row[i] = file.length();
            } else if (MediaStore.MediaColumns.DATA.equals(column)) {
                row[i] = file.getAbsolutePath();
            } else if (MediaStore.MediaColumns.DATE_MODIFIED.equals(column)) {
                row[i] = file.lastModified() / 1000L;
            } else {
                row[i] = null;
            }
        }

        final MatrixCursor cursor = new MatrixCursor(projection, 1);
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        final File file = uriToFile(uri);
        return file == null ? DEFAULT_MIME_TYPE : getFileType(file);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        if (uri == null || uri.getPath() == null) return null;
        return fileToUri(new File(uri.getPath()));
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        final File file = uriToFile(uri);
        if (file == null) return 0;
        try {
            return file.delete() ? 1 : 0;
        } catch (SecurityException e) {
            return 0;
        }
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        final File file = uriToFile(uri);
        if (file == null) {
            throw new FileNotFoundException("Unknown uri: " + uri);
        }
        if (mode == null) mode = "r";
        mode = mode.toLowerCase(Locale.ENGLISH);

        final int pfdMode;
        switch (mode) {
            case "r":
                pfdMode = ParcelFileDescriptor.MODE_READ_ONLY;
                break;
            case "w":
            case "wt":
                pfdMode = ParcelFileDescriptor.MODE_WRITE_ONLY
                        | ParcelFileDescriptor.MODE_CREATE
                        | ParcelFileDescriptor.MODE_TRUNCATE;
                break;
            case "wa":
                pfdMode = ParcelFileDescriptor.MODE_WRITE_ONLY
                        | ParcelFileDescriptor.MODE_CREATE
                        | ParcelFileDescriptor.MODE_APPEND;
                break;
            case "rw":
                pfdMode = ParcelFileDescriptor.MODE_READ_WRITE
                        | ParcelFileDescriptor.MODE_CREATE;
                break;
            case "rwt":
                pfdMode = ParcelFileDescriptor.MODE_READ_WRITE
                        | ParcelFileDescriptor.MODE_CREATE
                        | ParcelFileDescriptor.MODE_TRUNCATE;
                break;
            default:
                throw new IllegalArgumentException("Invalid mode: " + mode);
        }
        return ParcelFileDescriptor.open(file, pfdMode);
    }

    private static class FileNameRecord {
        String name;
        File file;
    }
}
