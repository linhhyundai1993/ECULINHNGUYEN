package com.khophutung.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/** Cho app camera ghi ảnh chụp vào bộ nhớ riêng của app (không cần quyền truy cập bộ nhớ). */
public class PhotoProvider extends ContentProvider {
    static final String AUTHORITY = "com.khophutung.app.photos";
    static final Uri URI = Uri.parse("content://" + AUTHORITY + "/label.jpg");

    static File photoFile(Context c) {
        File dir = new File(c.getCacheDir(), "photos");
        dir.mkdirs();
        return new File(dir, "label.jpg");
    }

    @Override public boolean onCreate() { return true; }

    /** content://.../export/<tên file>: file Excel vừa xuất (chỉ đọc) */
    private File exportFile(Uri uri) {
        java.util.List<String> seg = uri.getPathSegments();
        if (seg.size() == 2 && "export".equals(seg.get(0)) && !seg.get(1).contains("..") && !seg.get(1).contains("/"))
            return new File(new File(getContext().getCacheDir(), "export"), seg.get(1));
        return null;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File ex = exportFile(uri);
        if (ex != null) return ParcelFileDescriptor.open(ex, ParcelFileDescriptor.MODE_READ_ONLY);
        return ParcelFileDescriptor.open(photoFile(getContext()), ParcelFileDescriptor.parseMode(mode));
    }

    @Override public String getType(Uri uri) {
        File ex = exportFile(uri);
        if (ex != null) return ex.getName().endsWith(".json") ? "application/json" : "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        return "image/jpeg";
    }

    @Override
    public Cursor query(Uri uri, String[] proj, String sel, String[] args, String sort) {
        MatrixCursor c = new MatrixCursor(new String[]{ OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE });
        File ex = exportFile(uri);
        if (ex != null) c.addRow(new Object[]{ ex.getName(), ex.length() });
        else c.addRow(new Object[]{ "label.jpg", photoFile(getContext()).length() });
        return c;
    }

    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
