package com.khophutung.app;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.os.Environment;
import java.io.FileOutputStream;
import java.io.OutputStream;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import org.json.JSONObject;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.view.Window;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** Màn hình chính: hiển thị giao diện kho (assets/www) trong WebView, hỗ trợ chụp ảnh nhãn. */
public class MainActivity extends Activity {
    static final String HOST = "appassets.androidplatform.net";
    static final int REQ_IMAGE = 7;
    static final int REQ_CAMERA = 8;
    static final int REQ_DIR = 91;
    private PermissionRequest pendingPerm;
    private TextRecognizer recognizer;
    /** true khi app còn đang chạy (kể cả chạy ngầm); mất khi app bị tắt hẳn */
    static boolean alive = false;

    /** Trang web hỏi: app vừa được mở lại sau khi tắt hẳn? (để tự đăng xuất) */
    /** dịch chữ trên nhãn sang tiếng Việt bằng ML Kit (tải gói ngôn ngữ một lần, sau đó dịch không cần mạng) */
    private final Map<String, Translator> trs = new HashMap<>();
    private Translator tr(String src) {
        Translator t = trs.get(src);
        if (t == null) {
            t = Translation.getClient(new TranslatorOptions.Builder()
                .setSourceLanguage("zh".equals(src) ? TranslateLanguage.CHINESE : TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.VIETNAMESE).build());
            trs.put(src, t);
        }
        return t;
    }
    private void trDone(String id, JSONObject o) {
        final String js = "window.__trDone&&window.__trDone(" + JSONObject.quote(id) + "," + o.toString() + ")";
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript(js, null); });
    }
    /** tên dễ đọc của thư mục sao lưu đã chọn, ví dụ "Bộ nhớ trong/KhoPhuTung" */
    String dirLabelOf(Uri u) {
        try {
            String id = android.provider.DocumentsContract.getTreeDocumentId(u);
            int c = id.indexOf(':'); String vol = c >= 0 ? id.substring(0, c) : id, path = c >= 0 ? id.substring(c + 1) : "";
            return ("primary".equals(vol) ? "Bộ nhớ trong" : "Thẻ nhớ " + vol) + (path.isEmpty() ? "" : "/" + path);
        } catch (Exception e) { return u.toString(); }
    }
    Uri bkDir() {
        String s = getSharedPreferences("kho_bk", MODE_PRIVATE).getString("dir", "");
        if (s.isEmpty()) return null;
        Uri u = Uri.parse(s);
        for (android.content.UriPermission p : getContentResolver().getPersistedUriPermissions())
            if (p.getUri().equals(u) && p.isWritePermission()) return u;
        return null;
    }
    /** ghi file vào thư mục người dùng đã chọn, giữ 40 file sao lưu mới nhất */
    String saveToDir(Uri tree, String name, byte[] data, String mime) throws Exception {
        android.content.ContentResolver cr = getContentResolver();
        String docId = android.provider.DocumentsContract.getTreeDocumentId(tree);
        Uri parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, docId);
        Uri f = android.provider.DocumentsContract.createDocument(cr, parent, mime, name);
        if (f == null) throw new Exception("create");
        OutputStream os = cr.openOutputStream(f); os.write(data); os.close();
        try {
            Uri kids = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
            android.database.Cursor c = cr.query(kids, new String[]{ android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID, android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME, android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED }, null, null, null);
            java.util.List<String[]> L = new java.util.ArrayList<>();
            if (c != null) { while (c.moveToNext()) { String n = c.getString(1); if (n != null && n.startsWith("Sao-luu-kho-")) L.add(new String[]{ c.getString(0), String.valueOf(c.getLong(2)) }); } c.close(); }
            L.sort((a, b) -> Long.compare(Long.parseLong(b[1]), Long.parseLong(a[1])));
            for (int i = 40; i < L.size(); i++) android.provider.DocumentsContract.deleteDocument(cr, android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, L.get(i)[0]));
        } catch (Exception e) { }
        return dirLabelOf(tree) + "/" + name;
    }

    public class TranslateBridge {
        @JavascriptInterface public boolean ready() { return true; }
        @JavascriptInterface
        public void translate(final String id, final String text, final String src) {
            try {
                final Translator t = tr(src);
                t.downloadModelIfNeeded(new DownloadConditions.Builder().build())
                 .addOnSuccessListener(v -> t.translate(text)
                     .addOnSuccessListener(r -> { try { JSONObject o = new JSONObject(); o.put("text", r); trDone(id, o); } catch (Exception e) { } })
                     .addOnFailureListener(e -> { try { JSONObject o = new JSONObject(); o.put("error", String.valueOf(e.getMessage())); trDone(id, o); } catch (Exception x) { } }))
                 .addOnFailureListener(e -> { try { JSONObject o = new JSONObject(); o.put("error", "model:" + e.getMessage()); trDone(id, o); } catch (Exception x) { } });
            } catch (Exception e) { try { JSONObject o = new JSONObject(); o.put("error", String.valueOf(e.getMessage())); trDone(id, o); } catch (Exception x) { } }
        }
    }

    public class NotifyBridge {
        @JavascriptInterface public void show(int id, String title, String text) { Notifier.show(MainActivity.this, id, title, text); }
        @JavascriptInterface public void mail(String to, String subject, String body) {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"));
                    i.putExtra(Intent.EXTRA_EMAIL, new String[]{ to });
                    i.putExtra(Intent.EXTRA_SUBJECT, subject);
                    i.putExtra(Intent.EXTRA_TEXT, body);
                    startActivity(Intent.createChooser(i, "Gửi email báo lỗi"));
                } catch (Exception e) {
                    android.widget.Toast.makeText(MainActivity.this, "Không mở được ứng dụng email", android.widget.Toast.LENGTH_LONG).show();
                }
            });
        }
        @JavascriptInterface public void monthEnd(String text) { Notifier.scheduleMonthEnd(MainActivity.this, text); }
        @JavascriptInterface public void ask() {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
                runOnUiThread(() -> requestPermissions(new String[]{ "android.permission.POST_NOTIFICATIONS" }, 77));
        }
    }

    public class AppBridge {
        @JavascriptInterface public String version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
        }
        @JavascriptInterface
        public boolean coldStart() { boolean c = !alive; alive = true; return c; }
    }

    /** Cầu nối cho trang web gọi Google ML Kit đọc chữ (nhanh, chạy trên máy, không cần mạng). */
    public class OcrBridge {
        @JavascriptInterface
        public boolean ready() { return true; }

        @JavascriptInterface
        public void read(final String id, String b64) {
            Bitmap bmp = null;
            try {
                int comma = b64.indexOf(',');
                if (b64.startsWith("data:") && comma > 0) b64 = b64.substring(comma + 1);
                byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            } catch (Exception e) { }
            if (bmp == null) { send(id, null, "Ảnh lỗi"); return; }
            final InputImage img = InputImage.fromBitmap(bmp, 0);
            runOnUiThread(new Runnable() { public void run() {
                recognizer.process(img)
                    .addOnSuccessListener(t -> send(id, t.getText(), null))
                    .addOnFailureListener(e -> send(id, null, String.valueOf(e.getMessage())));
            }});
        }
    }

    /** Lưu file (Excel) vào thư mục Download và mở bảng chia sẻ (Zalo, Gmail, Drive...). */
    public class FileBridge {
        /** lưu file vào bộ nhớ app + thư mục Download, không mở bảng chia sẻ */
        @JavascriptInterface
        public String keep(String name, String b64, String mime) {
            try {
                name = name.replaceAll("[^A-Za-z0-9._-]", "_");
                byte[] data = Base64.decode(b64, Base64.DEFAULT);
                File dir = new File(getCacheDir(), "export"); dir.mkdirs();
                FileOutputStream o = new FileOutputStream(new File(dir, name)); o.write(data); o.close();
                String saved = "";
                if (Build.VERSION.SDK_INT >= 29) {
                    try {
                        ContentValues v = new ContentValues();
                        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                        Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                        if (u != null) { OutputStream os = getContentResolver().openOutputStream(u); os.write(data); os.close(); saved = "Download/" + name; }
                    } catch (Exception e) { }
                }
                return saved.isEmpty() ? name : saved;
            } catch (Exception e) { return "ERR:" + e.getMessage(); }
        }
        /** chọn thư mục sao lưu (một lần, app nhớ mãi) */
        @JavascriptInterface public void pickDir() {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                    startActivityForResult(i, REQ_DIR);
                } catch (Exception e) { if (web != null) web.evaluateJavascript("window.__dirPicked&&window.__dirPicked('')", null); }
            });
        }
        @JavascriptInterface public String dirLabel() { Uri u = bkDir(); return u == null ? "" : dirLabelOf(u); }
        /** có quyền ghi thẳng vào Bộ nhớ trong (thư mục gốc) không */
        @JavascriptInterface
        public boolean storageOk() {
            if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
            return checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
        /** mở màn hình cấp quyền "Quản lý tất cả tệp" (Android 11+) hoặc xin quyền ghi bộ nhớ (Android 10 trở xuống) */
        @JavascriptInterface
        public void askStorage() {
            runOnUiThread(() -> {
                try {
                    if (Build.VERSION.SDK_INT >= 30) {
                        Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName()));
                        try { startActivity(i); } catch (Exception e) { startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); }
                    } else requestPermissions(new String[]{ Manifest.permission.WRITE_EXTERNAL_STORAGE }, 78);
                } catch (Exception e) { }
            });
        }
        /** lưu file sao lưu vào thư mục riêng Bộ nhớ trong/KhoPhuTung (hoặc Download/KhoPhuTung nếu chưa cấp quyền), giữ 40 file mới nhất */
        @JavascriptInterface
        public String keepIn(String folder, String name, String b64, String mime) {
            try {
                name = name.replaceAll("[^A-Za-z0-9._-]", "_");
                folder = folder.replaceAll("[^A-Za-z0-9_-]", "");
                byte[] data = Base64.decode(b64, Base64.DEFAULT);
                File dir = new File(getCacheDir(), "export"); dir.mkdirs();
                FileOutputStream o = new FileOutputStream(new File(dir, name)); o.write(data); o.close();
                Uri tree = bkDir();
                if (tree != null) { try { return saveToDir(tree, name, data, mime); } catch (Exception e) { } }
                if (storageOk()) {
                    File root = new File(Environment.getExternalStorageDirectory(), folder); root.mkdirs();
                    FileOutputStream o3 = new FileOutputStream(new File(root, name)); o3.write(data); o3.close();
                    File[] fs = root.listFiles((d, n) -> n.startsWith("Sao-luu-kho-"));
                    if (fs != null && fs.length > 40) {
                        java.util.Arrays.sort(fs, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
                        for (int i = 40; i < fs.length; i++) fs[i].delete();
                    }
                    return "Bộ nhớ trong/" + folder + "/" + name;
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                    v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + folder);
                    Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (u == null) return "ERR:insert";
                    OutputStream os = getContentResolver().openOutputStream(u); os.write(data); os.close();
                    try {
                        android.database.Cursor c = getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            new String[]{ MediaStore.MediaColumns._ID },
                            MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ? AND " + MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?",
                            new String[]{ Environment.DIRECTORY_DOWNLOADS + "/" + folder + "%", "Sao-luu-kho-%" },
                            MediaStore.MediaColumns.DATE_ADDED + " DESC");
                        if (c != null) { int i = 0; while (c.moveToNext()) { if (++i > 40) getContentResolver().delete(android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0)), null, null); } c.close(); }
                    } catch (Exception e) { }
                    return "Download/" + folder + "/" + name;
                }
                File d2 = new File(getExternalFilesDir(null), folder); d2.mkdirs();
                FileOutputStream o2 = new FileOutputStream(new File(d2, name)); o2.write(data); o2.close();
                return d2.getAbsolutePath() + "/" + name;
            } catch (Exception e) { return "ERR:" + e.getMessage(); }
        }
        /** mở email gửi tới địa chỉ cho sẵn, đính kèm các file đã lưu bằng keep() */
        @JavascriptInterface
        public void mailFiles(final String to, final String subject, final String body, String names) {
            final java.util.ArrayList<Uri> us = new java.util.ArrayList<>();
            for (String n : names.split("\\|")) { n = n.replaceAll("[^A-Za-z0-9._-]", "_"); if (!n.isEmpty()) us.add(Uri.parse("content://" + PhotoProvider.AUTHORITY + "/export/" + n)); }
            runOnUiThread(() -> {
                try {
                    Intent it = new Intent(us.size() > 1 ? Intent.ACTION_SEND_MULTIPLE : Intent.ACTION_SEND);
                    it.setType("message/rfc822");
                    it.putExtra(Intent.EXTRA_EMAIL, new String[]{ to });
                    it.putExtra(Intent.EXTRA_SUBJECT, subject);
                    it.putExtra(Intent.EXTRA_TEXT, body);
                    if (us.size() > 1) it.putParcelableArrayListExtra(Intent.EXTRA_STREAM, us); else if (us.size() == 1) it.putExtra(Intent.EXTRA_STREAM, us.get(0));
                    if (!us.isEmpty()) { ClipData cd = ClipData.newRawUri("file", us.get(0)); for (int i = 1; i < us.size(); i++) cd.addItem(new ClipData.Item(us.get(i))); it.setClipData(cd); }
                    it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(it, "Gửi sao lưu qua email"));
                } catch (Exception e) {
                    android.widget.Toast.makeText(MainActivity.this, "Không mở được ứng dụng email", android.widget.Toast.LENGTH_LONG).show();
                }
            });
        }
        @JavascriptInterface
        public String save(String name, String b64, final String mime) {
            try {
                name = name.replaceAll("[^A-Za-z0-9._-]", "_");
                byte[] data = Base64.decode(b64, Base64.DEFAULT);
                File dir = new File(getCacheDir(), "export");
                dir.mkdirs();
                File f = new File(dir, name);
                FileOutputStream o = new FileOutputStream(f);
                o.write(data);
                o.close();
                String saved = "";
                if (Build.VERSION.SDK_INT >= 29) {
                    try {
                        ContentValues v = new ContentValues();
                        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                        Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                        if (u != null) {
                            OutputStream os = getContentResolver().openOutputStream(u);
                            os.write(data);
                            os.close();
                            saved = "Download/" + name;
                        }
                    } catch (Exception e) { }
                }
                final Uri share = Uri.parse("content://" + PhotoProvider.AUTHORITY + "/export/" + name);
                runOnUiThread(new Runnable() { public void run() {
                    try {
                        Intent it = new Intent(Intent.ACTION_SEND);
                        it.setType(mime);
                        it.putExtra(Intent.EXTRA_STREAM, share);
                        it.setClipData(ClipData.newRawUri("excel", share));
                        it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(Intent.createChooser(it, "Gửi file Excel"));
                    } catch (Exception e) { }
                }});
                return saved;
            } catch (Exception e) {
                return "ERR:" + e.getMessage();
            }
        }
    }

    /** Lấy tỷ giá ngân hàng (chỉ cho phép vài địa chỉ tỷ giá), trả kết quả cho trang web. */
    public class HttpBridge {
        @JavascriptInterface
        public void get(final String id, final String url) {
            new Thread(new Runnable() { public void run() {
                int code = 0; String body = null, err = null;
                try {
                    String host = Uri.parse(url).getHost();
                    if (host == null || !(host.endsWith("vietcombank.com.vn") || host.equals("open.er-api.com")) || !url.startsWith("https://"))
                        throw new Exception("host");
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(15000);
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) KhoPhuTung");
                    code = c.getResponseCode();
                    InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192]; int n;
                    while (in != null && (n = in.read(buf)) > 0 && bo.size() < 2000000) bo.write(buf, 0, n);
                    body = bo.toString("UTF-8");
                } catch (Exception e) { err = String.valueOf(e.getMessage()); }
                try {
                    JSONObject o = new JSONObject();
                    o.put("status", code);
                    if (body != null) o.put("body", body);
                    if (err != null) o.put("error", err);
                    final String js = "window.__httpDone&&window.__httpDone(" + JSONObject.quote(id) + "," + o.toString() + ")";
                    runOnUiThread(new Runnable() { public void run() { if (web != null) web.evaluateJavascript(js, null); } });
                } catch (Exception e) { }
            }}).start();
        }
    }

    private void send(String id, String text, String err) {
        try {
            JSONObject o = new JSONObject();
            if (text != null) o.put("text", text);
            if (err != null) o.put("error", err);
            final String js = "window.__ocrDone&&window.__ocrDone(" + JSONObject.quote(id) + "," + o.toString() + ")";
            runOnUiThread(new Runnable() { public void run() { if (web != null) web.evaluateJavascript(js, null); } });
        } catch (Exception e) { }
    }
    private WebView web;
    private ValueCallback<Uri[]> pending;
    private boolean fromCamera;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Window w = getWindow();
        w.setStatusBarColor(Color.rgb(0xee, 0xf0, 0xec));
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);

        recognizer = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
        web = new WebView(this);
        setContentView(web);
        web.addJavascriptInterface(new OcrBridge(), "NativeOcr");
        web.addJavascriptInterface(new FileBridge(), "NativeFile");
        web.addJavascriptInterface(new HttpBridge(), "NativeHttp");
        web.addJavascriptInterface(new AppBridge(), "NativeApp");
        web.addJavascriptInterface(new NotifyBridge(), "NativeNotify");
        web.addJavascriptInterface(new TranslateBridge(), "NativeTr");
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setTextZoom(100);
        s.setMediaPlaybackRequiresUserGesture(false);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return serve(r.getUrl());
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOST.equals(u.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) { }
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            /* camera trực tiếp trong app (màn hình quét mã) */
            @Override
            public void onPermissionRequest(final PermissionRequest r) {
                runOnUiThread(new Runnable() { public void run() {
                    boolean video = false;
                    for (String res : r.getResources()) if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res)) video = true;
                    if (!video) { r.deny(); return; }
                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        r.grant(new String[]{ PermissionRequest.RESOURCE_VIDEO_CAPTURE });
                    } else {
                        if (pendingPerm != null) pendingPerm.deny();
                        pendingPerm = r;
                        requestPermissions(new String[]{ Manifest.permission.CAMERA }, REQ_CAMERA);
                    }
                }});
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (pending != null) pending.onReceiveValue(null);
                pending = cb;
                Intent it;
                fromCamera = p.isCaptureEnabled();
                if (fromCamera) {
                    File f = PhotoProvider.photoFile(MainActivity.this);
                    f.delete();
                    Uri out = PhotoProvider.URI;
                    it = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                    it.putExtra(MediaStore.EXTRA_OUTPUT, out);
                    it.setClipData(ClipData.newRawUri("photo", out));
                    it.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } else {
                    it = new Intent(Intent.ACTION_GET_CONTENT);
                    it.addCategory(Intent.CATEGORY_OPENABLE);
                    it.setType("image/*");
                }
                try {
                    startActivityForResult(it, REQ_IMAGE);
                } catch (Exception e) {
                    pending.onReceiveValue(null);
                    pending = null;
                    return false;
                }
                return true;
            }
        });

        web.loadUrl("https://" + HOST + "/index.html");
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_DIR) {
            String label = "";
            if (res == RESULT_OK && data != null && data.getData() != null) {
                Uri u = data.getData();
                try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION); } catch (Exception e) { }
                getSharedPreferences("kho_bk", MODE_PRIVATE).edit().putString("dir", u.toString()).apply();
                label = dirLabelOf(u);
            }
            final String js = "window.__dirPicked&&window.__dirPicked(" + JSONObject.quote(label) + ")";
            if (web != null) web.evaluateJavascript(js, null);
            return;
        }
        if (req != REQ_IMAGE || pending == null) { super.onActivityResult(req, res, data); return; }
        Uri[] result = null;
        if (res == RESULT_OK) {
            if (fromCamera) {
                if (PhotoProvider.photoFile(this).length() > 0) result = new Uri[]{ PhotoProvider.URI };
            } else if (data != null && data.getData() != null) {
                result = new Uri[]{ data.getData() };
            }
        }
        pending.onReceiveValue(result);
        pending = null;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code == REQ_CAMERA && pendingPerm != null) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED)
                pendingPerm.grant(new String[]{ PermissionRequest.RESOURCE_VIDEO_CAPTURE });
            else pendingPerm.deny();
            pendingPerm = null;
        }
    }

    @Override
    protected void onDestroy() {
        if (isFinishing()) alive = false; // thoát hẳn bằng nút Quay lại
        super.onDestroy();
    }

    /** Nút Quay lại: để trang lùi về mục trước; chỉ thoát app khi đang ở màn hình chính */
    @Override
    public void onBackPressed() {
        if (web == null) { super.onBackPressed(); return; }
        web.evaluateJavascript("(window.__back&&window.__back())?'1':'0'", new android.webkit.ValueCallback<String>() {
            public void onReceiveValue(String v) {
                if (v == null || !v.contains("1")) MainActivity.super.onBackPressed();
            }
        });
    }

    private WebResourceResponse serve(Uri u) {
        if (!HOST.equals(u.getHost())) return null;
        String path = u.getPath();
        if (path == null || path.equals("/") || path.isEmpty()) path = "/index.html";
        if (path.contains("..")) return notFound();
        try {
            InputStream in = getAssets().open("www" + path);
            String mime = mime(path);
            boolean text = mime.startsWith("text/") || mime.contains("javascript") || mime.contains("json");
            Map<String, String> h = new HashMap<String, String>();
            h.put("Access-Control-Allow-Origin", "*");
            h.put("Cache-Control", "no-cache");
            return new WebResourceResponse(mime, text ? "utf-8" : null, 200, "OK", h, in);
        } catch (IOException e) {
            return notFound();
        }
    }

    private WebResourceResponse notFound() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
    }

    private static String mime(String p) {
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js")) return "application/javascript";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".json")) return "application/json";
        if (p.endsWith(".wasm")) return "application/wasm";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".svg")) return "image/svg+xml";
        return "application/octet-stream";
    }
}
