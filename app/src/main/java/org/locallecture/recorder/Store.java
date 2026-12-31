package org.locallecture.recorder;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

final class Store {
    static File recordings(Context c) {
        File dir = new File(c.getFilesDir(), "recordings");
        if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("Нет доступа к папке записей");
        return dir;
    }
    static File file(Context c, String id, String suffix) {
        if (id == null || !id.matches("[0-9A-Za-z_-]+")) throw new IllegalArgumentException("Invalid id");
        return new File(recordings(c), id + suffix);
    }
    static String newId() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date())
                + "_" + UUID.randomUUID().toString().substring(0, 8);
    }
    static void save(Context c, String id, JSONObject data) throws Exception {
        write(file(c,id,".json"),data.toString());
    }
    static JSONObject metadata(Context c, String id) {
        try { return new JSONObject(read(file(c, id, ".json"))); }
        catch (Exception e) { return new JSONObject(); }
    }
    static String read(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f);
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }
    static void move(File src, File dst) throws Exception {
        try {
            java.nio.file.Files.move(src.toPath(), dst.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            java.nio.file.Files.move(src.toPath(), dst.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }
    static void write(File f, String text) throws Exception {
        File tmp = new File(f.getPath()+".writing");
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
                out.flush();
                out.getFD().sync();
            }
            move(tmp, f);
        } finally {
            if (tmp.exists()) tmp.delete();
        }
    }
    static String text(File f) {
        try { return read(f); } catch (Exception e) { return ""; }
    }
    static String time(long ms) {
        long s = Math.max(0,ms/1000);
        return String.format(Locale.US,"%02d:%02d:%02d",s/3600,(s/60)%60,s%60);
    }
    static long duration(File f) {return Math.max(0, f.length()-Wave.HEADER)/32;}
    static String name(Context c, android.net.Uri uri) {
        if (uri == null) return "Файл";
        try(android.database.Cursor cursor=c.getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)) {
            if (cursor!=null && cursor.moveToFirst() && !cursor.isNull(0)) {
                String display = cursor.getString(0);
                if (display != null && !display.trim().isEmpty()) return clean(display);
            }
        }catch(Exception ignored){}
        String seg = uri.getLastPathSegment();
        if (seg != null && !seg.trim().isEmpty()) {
            int sep = Math.max(seg.lastIndexOf('/'), seg.lastIndexOf(':'));
            if (sep >= 0 && sep + 1 < seg.length()) seg = seg.substring(sep + 1);
            String cleaned = clean(seg);
            if (!"Файл".equals(cleaned)) return cleaned;
        }
        return "Файл";
    }
    static String clean(String value) {
        String s=value.replaceAll("[/\\\\:*?\"<>|\\p{Cntrl}]+","_").trim();
        if(s.isEmpty()||s.equals(".")||s.equals(".."))return "Файл";
        if(s.length()>80)s=s.substring(0,56)+"_"+s.substring(s.length()-18);
        return s;
    }
    static File asset(Context c, String name) throws Exception {
        File dir = new File(c.getFilesDir(), "models");
        if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("Нет доступа к модели");
        File target = new File(dir, name);
        long expected;
        try (AssetFileDescriptor fd = c.getAssets().openFd("models/" + name)) { expected = fd.getLength(); }
        if (target.isFile() && target.length() == expected) return target;
        File tmp = new File(dir, name + ".tmp");
        try {
            try (InputStream in = c.getAssets().open("models/" + name);
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                out.flush();
                out.getFD().sync();
            }
            if (tmp.length() != expected) throw new IllegalStateException("Модель скопирована не полностью");
            move(tmp, target);
            return target;
        } finally {
            if (tmp.exists()) tmp.delete();
        }
    }
    private Store() {}
}
