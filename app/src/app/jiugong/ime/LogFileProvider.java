package app.jiugong.ime;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.*;

/** Read-only provider for short-lived exported diagnostic files. */
public final class LogFileProvider extends ContentProvider {
    static final String MIME = "text/plain";
    private static final String AUTHORITY = "app.jiugong.ime.logs";

    static File directory(Context context) { return new File(context.getCacheDir(), "log-share"); }

    static boolean clean(Context context) {
        File root = directory(context);
        File[] files = root.listFiles();
        if (files == null) return !root.exists();
        boolean success = true;
        for (File file : files) {
            File[] children = file.isDirectory() ? file.listFiles() : null;
            if (children != null) for (File child : children) success &= child.delete();
            success &= file.delete();
        }
        return success;
    }

    static Uri uri(File file) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY)
                .appendPath(file.getParentFile().getName()).appendPath(file.getName()).build();
    }

    private File resolve(Uri uri) {
        List<String> parts = uri.getPathSegments();
        if (!AUTHORITY.equals(uri.getAuthority()) || parts.size() != 2
                || !parts.get(0).matches("share-[0-9a-f-]{36}")
                || !parts.get(1).matches("jiugong-log-[0-9]{8}-[0-9]{6}\\.txt")) throw new SecurityException();
        File file = new File(new File(directory(getContext()), parts.get(0)), parts.get(1));
        if (!file.isFile()) throw new SecurityException();
        return file;
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { resolve(uri); return MIME; }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        File file = resolve(uri);
        if (projection == null) projection = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(projection, 1);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : projection) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(file.getName());
            else if (OpenableColumns.SIZE.equals(column)) row.add(file.length());
            else row.add(null);
        }
        return cursor;
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
