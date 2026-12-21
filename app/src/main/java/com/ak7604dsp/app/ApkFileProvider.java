package com.ak7604dsp.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Minimal zero-dependency ContentProvider serving the downloaded update APK from cacheDir
 * to Android's package installer on Android 7.0+ without AndroidX FileProvider.
 */
public class ApkFileProvider extends ContentProvider {
    public static final String AUTHORITY = "com.ak7604dsp.app.apkprovider";
    public static final String APK_FILE_NAME = "ak7604dsp_update.apk";
    public static final Uri CONTENT_URI = Uri.parse("content://" + AUTHORITY + "/update.apk");
    private static final String MIME_APK = "application/vnd.android.package-archive";

    @Override
    public boolean onCreate() {
        return true;
    }

    private File getApkFile() {
        if (getContext() == null) return null;
        return new File(getContext().getCacheDir(), APK_FILE_NAME);
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = getApkFile();
        if (f == null || !f.exists()) {
            throw new FileNotFoundException("Update APK not found");
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return MIME_APK;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File f = getApkFile();
        String[] cols = (projection != null && projection.length > 0)
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = "ak7604dsp.apk";
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = (f != null && f.exists()) ? f.length() : 0L;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
