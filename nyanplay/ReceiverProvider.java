package dev.univ.nyanplay;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.FileNotFoundException;

// Only the package installer receives a temporary read grant for these fixed APK files.
public final class ReceiverProvider extends ContentProvider {
    private void check(Uri uri) {
        if (!"dev.univ.nyanplay.receiver".equals(uri.getAuthority()) || (!"/receiver.apk".equals(uri.getPath()) && !"/update.apk".equals(uri.getPath())))
            throw new IllegalArgumentException();
    }
    private java.io.File file(Uri uri){
        return "/update.apk".equals(uri.getPath())?new java.io.File(getContext().getFilesDir(),"update.apk"):ReceiverInstaller.archive(getContext());
    }
    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { check(uri); return "application/vnd.android.package-archive"; }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        check(uri);
        if (!"r".equals(mode)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        check(uri);
        String[] columns = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns);
        Object[] values = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) values[i] = "/update.apk".equals(uri.getPath())?"Purragan.apk":"Purragan-receiver.apk";
            else if (OpenableColumns.SIZE.equals(columns[i])) values[i] = file(uri).length();
        }
        cursor.addRow(values);
        return cursor;
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
