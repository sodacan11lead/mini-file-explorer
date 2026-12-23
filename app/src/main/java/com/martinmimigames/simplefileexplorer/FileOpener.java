package com.martinmimigames.simplefileexplorer;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;

import static android.app.Activity.RESULT_OK;

class FileOpener {

    private static final String SHARE_FILE_WITH = "Share with";
    private final Activity activity;
    boolean isRequestDocument;

    FileOpener(Activity activity) {
        this.activity = activity;
    }

    void open(final File file) {
        if (file == null) return;
        final Intent intent = new Intent(Intent.ACTION_VIEW);
        final Uri uri = getUriFromFile(file);
        intent.setDataAndType(uri, FileProvider.getFileType(file));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
            intent.setClipData(ClipData.newRawUri("", uri));
        }
        // read write permission can be granted if Android 7.0+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (isRequestDocument) {
            activity.setResult(RESULT_OK, intent);
            activity.finish();
            return;
        }
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, "No app found to open this file", Toast.LENGTH_SHORT).show();
        }
    }

    void share(File[] files) {
        if (files == null || files.length == 0) return;
        if (isRequestDocument) {
            open(files[0]);
            return;
        }

        final boolean multiple = Build.VERSION.SDK_INT >= Build.VERSION_CODES.DONUT && files.length > 1;
        final ArrayList<Uri> uris = new ArrayList<>(files.length);
        final String mimeType;

        if (multiple) {
            String generalMimetype = null;
            for (File file : files) {
                uris.add(getUriFromFile(file));
                final String mimetype = FileProvider.getFileType(file);
                if (generalMimetype == null) {
                    generalMimetype = mimetype;
                    continue;
                }
                if (generalMimetype.equals("*/*") || generalMimetype.equals(mimetype)) continue;
                final String type = mimetype.split("/")[0];
                if (generalMimetype.startsWith(type + "/"))
                    generalMimetype = type + "/*";
                else
                    generalMimetype = "*/*";
            }
            mimeType = generalMimetype == null ? "*/*" : generalMimetype;
        } else {
            uris.add(getUriFromFile(files[0]));
            mimeType = FileProvider.getFileType(files[0]);
        }

        final Intent intent = new Intent(multiple ? Intent.ACTION_SEND_MULTIPLE : Intent.ACTION_SEND);
        intent.setType(mimeType);
        if (multiple) {
            intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        } else {
            intent.putExtra(Intent.EXTRA_SUBJECT, files[0].getName());
            intent.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        }
        // Let receiving apps read the content:// URIs exposed by our FileProvider.
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
            final ClipData clipData = ClipData.newRawUri("", uris.get(0));
            for (int i = 1; i < uris.size(); i++) {
                clipData.addItem(new ClipData.Item(uris.get(i)));
            }
            intent.setClipData(clipData);
        }
        try {
            activity.startActivity(Intent.createChooser(intent, SHARE_FILE_WITH));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, "No app found to share with", Toast.LENGTH_SHORT).show();
        }
    }

    private Uri getUriFromFile(File file) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT)
            return FileProvider.fileToUri(file);
        else
            return Uri.fromFile(file);
    }
}
