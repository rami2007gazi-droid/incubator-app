package __PKG__;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import androidx.activity.result.ActivityResult;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * نسخ احتياطي إلى ملف خارج التطبيق.
 * auto({name,text})   -> يكتب الملف في مجلد التنزيلات بصمت (أندرويد 10+)
 * saveAs({name,text}) -> يفتح نافذة اختيار مكان الحفظ (تنزيلات، درايف...)
 * restore()           -> يفتح نافذة اختيار ملف ويعيد نصه {text}
 */
@CapacitorPlugin(name = "Backup")
public class BackupPlugin extends Plugin {

    @PluginMethod
    public void auto(PluginCall call) {
        String name = call.getString("name", "hatchery-backup.json");
        String text = call.getString("text", "");
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            call.reject("unsupported");
            return;
        }
        try {
            ContentResolver cr = getContext().getContentResolver();
            Uri coll = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            Uri target = null;
            Cursor c = cr.query(coll, new String[]{MediaStore.Downloads._ID},
                    MediaStore.Downloads.DISPLAY_NAME + "=?", new String[]{name}, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) target = ContentUris.withAppendedId(coll, c.getLong(0));
                } finally {
                    c.close();
                }
            }
            if (target == null) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                v.put(MediaStore.Downloads.MIME_TYPE, "application/json");
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                target = cr.insert(coll, v);
            }
            if (target == null) {
                call.reject("insert failed");
                return;
            }
            OutputStream os = cr.openOutputStream(target, "wt");
            if (os == null) {
                call.reject("open failed");
                return;
            }
            try {
                os.write(text.getBytes(StandardCharsets.UTF_8));
            } finally {
                os.close();
            }
            // الاحتفاظ بآخر keep نسخة مؤرّخة فقط (الملفات التي أنشأها التطبيق نفسه)
            String prefix = call.getString("prefix", "");
            int keep = call.getInt("keep", 0);
            if (!prefix.isEmpty() && keep > 0) {
                Cursor pc = cr.query(coll, new String[]{MediaStore.Downloads._ID},
                        MediaStore.Downloads.DISPLAY_NAME + " LIKE ?", new String[]{prefix + "%"},
                        MediaStore.Downloads.DISPLAY_NAME + " DESC");
                if (pc != null) {
                    try {
                        int i = 0;
                        while (pc.moveToNext()) {
                            if (++i > keep) cr.delete(ContentUris.withAppendedId(coll, pc.getLong(0)), null, null);
                        }
                    } finally {
                        pc.close();
                    }
                }
            }
            JSObject r = new JSObject();
            r.put("path", "Download/" + name);
            call.resolve(r);
        } catch (Exception e) {
            call.reject("auto failed: " + e.getMessage());
        }
    }

    // يحذف نسخ التطبيق المؤرّخة (باسم يبدأ بـ prefix) ما عدا ملف except
    @PluginMethod
    public void purge(PluginCall call) {
        String prefix = call.getString("prefix", "");
        String except = call.getString("except", "");
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || prefix.isEmpty()) {
            call.resolve();
            return;
        }
        try {
            ContentResolver cr = getContext().getContentResolver();
            Uri coll = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            Cursor c = cr.query(coll, new String[]{MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME},
                    MediaStore.Downloads.DISPLAY_NAME + " LIKE ?", new String[]{prefix + "%"}, null);
            int n = 0;
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        if (!except.equals(c.getString(1))) {
                            cr.delete(ContentUris.withAppendedId(coll, c.getLong(0)), null, null);
                            n++;
                        }
                    }
                } finally {
                    c.close();
                }
            }
            JSObject r = new JSObject();
            r.put("deleted", n);
            call.resolve(r);
        } catch (Exception e) {
            call.reject("purge failed: " + e.getMessage());
        }
    }

    @PluginMethod
    public void saveAs(PluginCall call) {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        i.putExtra(Intent.EXTRA_TITLE, call.getString("name", "hatchery-backup.json"));
        startActivityForResult(call, i, "onSaved");
    }

    @ActivityCallback
    private void onSaved(PluginCall call, ActivityResult result) {
        if (call == null) return;
        Intent data = result.getData();
        if (result.getResultCode() != Activity.RESULT_OK || data == null || data.getData() == null) {
            JSObject r = new JSObject();
            r.put("cancelled", true);
            call.resolve(r);
            return;
        }
        try {
            OutputStream os = getContext().getContentResolver().openOutputStream(data.getData(), "wt");
            if (os == null) {
                call.reject("open failed");
                return;
            }
            try {
                os.write(call.getString("text", "").getBytes(StandardCharsets.UTF_8));
            } finally {
                os.close();
            }
            JSObject r = new JSObject();
            r.put("uri", data.getData().toString());
            call.resolve(r);
        } catch (Exception e) {
            call.reject("save failed: " + e.getMessage());
        }
    }

    @PluginMethod
    public void restore(PluginCall call) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(call, i, "onRestored");
    }

    @ActivityCallback
    private void onRestored(PluginCall call, ActivityResult result) {
        if (call == null) return;
        Intent data = result.getData();
        if (result.getResultCode() != Activity.RESULT_OK || data == null || data.getData() == null) {
            JSObject r = new JSObject();
            r.put("cancelled", true);
            call.resolve(r);
            return;
        }
        try {
            InputStream in = getContext().getContentResolver().openInputStream(data.getData());
            if (in == null) {
                call.reject("open failed");
                return;
            }
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > 8 * 1024 * 1024) {
                        call.reject("file too large");
                        return;
                    }
                }
            } finally {
                in.close();
            }
            JSObject r = new JSObject();
            r.put("text", new String(bo.toByteArray(), StandardCharsets.UTF_8));
            call.resolve(r);
        } catch (Exception e) {
            call.reject("restore failed: " + e.getMessage());
        }
    }
}
