package org.locallecture.recorder;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.JSONObject;

/**
 * Publishes finished audio (.m4a by default or .wav) and transcripts (.txt) into public
 * Download/Umarell/<Topic>[/<Subtopic>]/ via MediaStore (API 29+, zero runtime permissions)
 * without duplicating storage. Supports audio-only and text-only records.
 */
final class PublicStore {
    static final String ROOT_DIR = "Umarell";
    static final String DISPLAY_PATH = "Download/Umarell";
    static final String PREF_FORMAT = "audio_format";

    static final class AudioReader implements Closeable {
        private final RandomAccessFile raf;
        private final ParcelFileDescriptor pfd;
        private final FileInputStream fis;
        private final FileChannel ch;
        private final long len;

        AudioReader(File file) throws IOException {
            raf = new RandomAccessFile(file, "r");
            pfd = null; fis = null; ch = null;
            len = raf.length();
        }

        AudioReader(Context c, Uri uri) throws IOException {
            raf = null;
            ParcelFileDescriptor opened = c.getContentResolver().openFileDescriptor(uri, "r");
            if (opened == null) throw new FileNotFoundException("Аудио не найдено");
            pfd = opened;
            fis = new FileInputStream(pfd.getFileDescriptor());
            ch = fis.getChannel();
            long size = ch.size();
            if (size <= 0) {
                long stat = pfd.getStatSize();
                if (stat > 0) size = stat;
            }
            len = Math.max(0, size);
        }

        long length() { return len; }

        void seek(long pos) throws IOException {
            if (raf != null) raf.seek(pos);
            else ch.position(pos);
        }

        long position() throws IOException {
            return raf != null ? raf.getFilePointer() : ch.position();
        }

        int read(byte[] buf, int off, int count) throws IOException {
            if (raf != null) return raf.read(buf, off, count);
            ByteBuffer bb = ByteBuffer.wrap(buf, off, count);
            return ch.read(bb);
        }

        void readFully(byte[] buf, int off, int count) throws IOException {
            if (raf != null) {
                raf.readFully(buf, off, count);
                return;
            }
            int got = 0;
            while (got < count) {
                int n = read(buf, off + got, count - got);
                if (n < 0) throw new EOFException();
                got += n;
            }
        }

        @Override public void close() throws IOException {
            IOException err = null;
            if (raf != null) {
                try { raf.close(); } catch (IOException e) { err = e; }
            }
            if (fis != null) {
                try { fis.close(); } catch (IOException e) { if (err == null) err = e; }
            }
            if (pfd != null) {
                try { pfd.close(); } catch (IOException e) { if (err == null) err = e; }
            }
            if (err != null) throw err;
        }
    }

    static boolean preferM4a(Context c) {
        return !"wav".equals(c.getSharedPreferences("settings", Context.MODE_PRIVATE).getString(PREF_FORMAT, "m4a"));
    }

    static String audioExt(JSONObject m) {
        return m != null && "m4a".equalsIgnoreCase(m.optString("audioFormat", "")) ? ".m4a" : ".wav";
    }

    static String stripAudioExt(String name) {
        if (name == null) return null;
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".wav") || lower.endsWith(".m4a")) return name.substring(0, name.length() - 4);
        return name;
    }

    static Uri audioUri(JSONObject m) {
        if (m == null) return null;
        String s = m.optString("audioUri", "").trim();
        return s.isEmpty() ? null : Uri.parse(s);
    }

    static Uri textUri(JSONObject m) {
        if (m == null) return null;
        String s = m.optString("textUri", "").trim();
        return s.isEmpty() ? null : Uri.parse(s);
    }

    static String safeName(String value, String fallback) {
        if (value == null) return fallback;
        String s = value.replace(':', '-')
                .replaceAll("[/\\\\*?\"<>|\\p{Cntrl}]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        while (s.endsWith(".")) s = s.substring(0, s.length() - 1).trim();
        if (s.isEmpty() || s.equals(".") || s.equals("..")) return fallback;
        if (s.length() > 72) s = s.substring(0, 72).trim();
        return s;
    }

    static String folderName(JSONObject m) {
        String course = Subjects.normalizeCourseName(m == null ? "" : m.optString("course", ""));
        return safeName(course, Subjects.NONE_NAME);
    }

    static String subtopicName(JSONObject m) {
        if (m == null) return "";
        String sub = m.optString("subtopic", "").trim();
        if (sub.isEmpty()) return "";
        return safeName(sub, "");
    }

    static String relativePath(JSONObject m) {
        String base = Environment.DIRECTORY_DOWNLOADS + "/" + ROOT_DIR + "/" + folderName(m) + "/";
        String sub = subtopicName(m);
        return sub.isEmpty() ? base : base + sub + "/";
    }

    /** File name stem on disk (adds date for generic titles like "Запись" or contact names to keep files distinct). */
    static String fileStem(JSONObject m) {
        String rawTitle = m == null ? "Запись" : m.optString("title", "Запись");
        String title = safeName(rawTitle, "Запись");
        String course = folderName(m);
        String sub = subtopicName(m);
        long created = m == null ? 0 : m.optLong("created", 0);
        boolean generic = title.equalsIgnoreCase("Запись")
                || title.equalsIgnoreCase(course)
                || (!sub.isEmpty() && title.equalsIgnoreCase(sub))
                || Subjects.CALLS_NAME.equalsIgnoreCase(course);
        if (generic && created > 0 && !title.matches(".*\\d{2}\\.\\d{2}.*")) {
            String stamp = new SimpleDateFormat("dd.MM, HH-mm", Locale.US).format(new Date(created));
            return safeName(title + " · " + stamp, title);
        }
        return title;
    }

    static boolean hasAudio(Context c, String id, JSONObject m) {
        if (Store.file(c, id, ".wav").length() > Wave.HEADER) return true;
        Uri u = audioUri(m);
        return u != null && exists(c, u);
    }

    static boolean hasText(Context c, String id) {
        return Store.file(c, id, ".segments").length() > 0;
    }

    static boolean hasRecord(Context c, String id, JSONObject m) {
        // A provider can be unavailable even for a valid URI. Only an explicit delete
        // may remove the record, its private transcript, marks and attachments.
        return audioUri(m) != null || Store.file(c, id, ".wav").length() > Wave.HEADER
                || hasText(c, id) || Store.file(c, id, ".partial").length() > 0
                || Store.file(c, id, ".marks").length() > 0 || Store.file(c, id, ".photos").length() > 0
                || Materials.list(c, id).length > 0;
    }

    static void readIndex(Context c, String activeId, Set<Long> liveDownloads,
                          Map<String,JSONObject> entries, Set<String> playable) {
        entries.clear();
        playable.clear();
        File[] files = Store.recordings(c).listFiles((dir, n) -> n.endsWith(".json"));
        if (files == null) return;
        for (File f : files) {
            String id = f.getName().substring(0, f.getName().length() - 5);
            if (id.equals(activeId) || id.equals(CallSync.activeId) || RecordingService.isHidden(id)) continue;
            JSONObject m = Store.metadata(c, id);
            if (!hasRecord(c, id, m)) continue;
            entries.put(id, m);
            if (isAudioAlive(c, id, m, liveDownloads)) playable.add(id);
        }
    }

    static long durationMs(Context c, String id, JSONObject m) {
        File local = Store.file(c, id, ".wav");
        if (local.length() > Wave.HEADER) return Store.duration(local);
        long saved = m == null ? 0 : m.optLong("durationMs", 0);
        if (saved > 0) return saved;
        if (".wav".equals(audioExt(m))) {
            long bytes = audioSize(c, id, m);
            return Math.max(0, bytes - Wave.HEADER) / 32;
        }
        return 0;
    }

    static long audioSize(Context c, String id, JSONObject m) {
        File local = Store.file(c, id, ".wav");
        if (local.length() > Wave.HEADER) return local.length();
        if (m != null && m.optBoolean("audioDeleted", false)) return 0;
        long saved = m == null ? 0 : m.optLong("audioBytes", 0);
        if (saved > 0) return saved;
        Uri u = audioUri(m);
        if (u != null) {
            try (ParcelFileDescriptor pfd = c.getContentResolver().openFileDescriptor(u, "r")) {
                if (pfd != null && pfd.getStatSize() > 0) return pfd.getStatSize();
            } catch (Exception ignored) {}
        }
        return 0;
    }

    static AudioReader openReader(Context c, String id, JSONObject m) throws IOException {
        File local = Store.file(c, id, ".wav");
        if (local.length() > Wave.HEADER) return new AudioReader(local);
        Uri u = audioUri(m);
        if (u != null) return new AudioReader(c, u);
        throw new FileNotFoundException("Аудио не найдено");
    }

    static InputStream openAudioStream(Context c, String id, JSONObject m) throws IOException {
        File local = Store.file(c, id, ".wav");
        if (local.length() > Wave.HEADER) return new FileInputStream(local);
        Uri u = audioUri(m);
        if (u != null) {
            InputStream in = c.getContentResolver().openInputStream(u);
            if (in != null) return in;
        }
        throw new FileNotFoundException("Аудио не найдено");
    }

    static boolean exists(Context c, Uri uri) {
        if (uri == null) return false;
        if ("file".equals(uri.getScheme())) {
            String path = uri.getPath();
            return path != null && new File(path).length() > 0;
        }
        try (Cursor cur = c.getContentResolver().query(uri, new String[]{MediaStore.MediaColumns._ID}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) return true;
        } catch (Exception ignored) {}
        try (ParcelFileDescriptor pfd = c.getContentResolver().openFileDescriptor(uri, "r")) {
            return pfd != null;
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Fast single-query snapshot of all MediaStore.Downloads row IDs owned by Umarell. */
    static Set<Long> liveDownloadIds(Context c) {
        if (Build.VERSION.SDK_INT < 29) return null;
        HashSet<Long> set = new HashSet<>();
        try (Cursor cur = c.getContentResolver().query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Downloads._ID}, null, null, null)) {
            if (cur == null) return null;
            while (cur.moveToNext()) set.add(cur.getLong(0));
            return set;
        } catch (Exception e) {
            return null;
        }
    }

    static boolean isUriAlive(Context c, Uri u, Set<Long> liveDownloads) {
        if (u == null) return false;
        if (liveDownloads != null && Build.VERSION.SDK_INT >= 29 && "content".equals(u.getScheme())) {
            try {
                if (liveDownloads.contains(ContentUris.parseId(u))) return true;
            } catch (Exception ignored) {}
        }
        return exists(c, u);
    }

    static boolean isAudioAlive(Context c, String id, JSONObject m, Set<Long> liveDownloads) {
        if (Store.file(c, id, ".wav").length() > Wave.HEADER) return true;
        return isUriAlive(c, audioUri(m), liveDownloads);
    }

    /**
     * Publishes private .wav (encoding to compact .m4a if preferred, moving so audio is not duplicated)
     * and .txt into Download/Umarell/<Topic>[/<Subtopic>]/.
     */
    static void publish(Context c, String id, JSONObject m) {
        if (m == null) m = Store.metadata(c, id);
        File local = Store.file(c, id, ".wav");
        String base = fileStem(m);
        boolean changed = false;

        if (local.length() > Wave.HEADER) {
            try { Wave.repair(local); } catch (Exception ignored) {}
            long dur = Store.duration(local);
            String peaks = m.optString("peaks", "");
            if (peaks.length() != 75) peaks = AudioEncode.computePeaks(local);
            try {
                if (m.optLong("durationMs", 0) != dur) { m.put("durationMs", dur); changed = true; }
                if (peaks.length() == 75 && !peaks.equals(m.optString("peaks", ""))) { m.put("peaks", peaks); changed = true; }
                if (m.optBoolean("audioDeleted", false)) { m.remove("audioDeleted"); changed = true; }
            } catch (Exception ignored) {}

            Uri existingAudio = audioUri(m);
            if (existingAudio == null || !exists(c, existingAudio)) {
                File source = local;
                File encoded = null;
                String fmt = "wav", ext = ".wav", mime = "audio/wav";
                if (preferM4a(c)) {
                    File tmpM4a = new File(c.getCacheDir(), "enc_" + id + ".m4a");
                    try {
                        AudioEncode.wavToM4a(local, tmpM4a);
                        source = tmpM4a;
                        encoded = tmpM4a;
                        fmt = "m4a"; ext = ".m4a"; mime = "audio/mp4";
                    } catch (Throwable e) {
                        android.util.Log.w("Umarell", "AAC encode fallback to WAV", e);
                        tmpM4a.delete();
                    }
                }
                try {
                    Uri created = writePublicAudio(c, source, m, base + ext, mime);
                    if (created != null) {
                        m.put("audioUri", created.toString());
                        m.put("audioFormat", fmt);
                        m.put("audioBytes", source.length());
                        String actual = stripAudioExt(queryDisplayName(c, created));
                        if (actual != null && !actual.isEmpty()) base = actual;
                        Store.save(c, id, m);
                        changed = false;
                        local.delete();
                    } else {
                        m.put("audioBytes", local.length());
                        changed = true;
                    }
                } catch (Exception e) {
                    android.util.Log.w("Umarell", "Failed to save audioUri metadata", e);
                } finally {
                    if (encoded != null) encoded.delete();
                }
            }
        } else {
            Uri existingAudio = audioUri(m);
            if (existingAudio != null) {
                String actual = stripAudioExt(queryDisplayName(c, existingAudio));
                if (actual != null && !actual.isEmpty()) base = actual;
            }
        }

        String plain = Materials.transcriptWithPhotos(c, id, false, false);
        if (!plain.trim().isEmpty()) {
            Uri tUri = writeOrUpdatePublicText(c, m, base, plain);
            if (tUri != null && !tUri.toString().equals(m.optString("textUri", ""))) {
                try {
                    m.put("textUri", tUri.toString());
                    changed = true;
                } catch (Exception ignored) {}
            }
        }

        if (changed) {
            try { Store.save(c, id, m); } catch (Exception ignored) {}
        }
    }

    /** Updates public .txt after transcript edits or segment deletion. */
    static void syncText(Context c, String id) {
        JSONObject m = Store.metadata(c, id);
        if (audioUri(m) == null && textUri(m) == null && !m.optBoolean("audioDeleted", false)) return;
        String plain = Materials.transcriptWithPhotos(c, id, false, false);
        Uri tUri = textUri(m);
        if (plain.trim().isEmpty()) {
            if (tUri != null) {
                deleteUri(c, tUri);
                m.remove("textUri");
                try { Store.save(c, id, m); } catch (Exception ignored) {}
            }
            return;
        }
        String base = fileStem(m);
        Uri aUri = audioUri(m);
        if (aUri != null) {
            String actual = stripAudioExt(queryDisplayName(c, aUri));
            if (actual != null && !actual.isEmpty()) base = actual;
        }
        Uri updated = writeOrUpdatePublicText(c, m, base, plain);
        if (updated != null && !updated.toString().equals(m.optString("textUri", ""))) {
            try {
                m.put("textUri", updated.toString());
                Store.save(c, id, m);
            } catch (Exception ignored) {}
        }
    }

    /** Updates public filename and topic subfolder after rename or move-to-topic. */
    static void syncMeta(Context c, String id, JSONObject m) {
        if (m == null) m = Store.metadata(c, id);
        String base = fileStem(m);
        String ext = audioExt(m);
        String rel = relativePath(m);
        Uri aUri = audioUri(m);
        Uri tUri = textUri(m);
        boolean changed = false;

        if (aUri != null) {
            Uri moved = moveOrRenameUri(c, aUri, rel, base + ext);
            if (moved != null && !moved.equals(aUri)) {
                try { m.put("audioUri", moved.toString()); changed = true; } catch (Exception ignored) {}
                aUri = moved;
            }
            String actual = stripAudioExt(queryDisplayName(c, aUri));
            if (actual != null && !actual.isEmpty()) base = actual;
        }
        if (tUri != null) {
            Uri moved = moveOrRenameUri(c, tUri, rel, base + ".txt");
            if (moved != null && !moved.equals(tUri)) {
                try { m.put("textUri", moved.toString()); changed = true; } catch (Exception ignored) {}
            }
        }
        if (changed) {
            try { Store.save(c, id, m); } catch (Exception ignored) {}
        }
    }

    /** Renames a topic across all recordings and moves their files in Download/Umarell/. */
    static int renameSubjectRecords(Context c, String oldCourse, String newCourse, String skipId) {
        if (oldCourse == null || newCourse == null || oldCourse.equals(newCourse)) return 0;
        File[] files = Store.recordings(c).listFiles((d, n) -> n.endsWith(".json"));
        if (files == null) return 0;
        int count = 0;
        for (File f : files) {
            String id = f.getName().substring(0, f.getName().length() - 5);
            if (id.equals(skipId) || id.startsWith("qa_") || RecordingService.isHidden(id)) continue;
            JSONObject m = Store.metadata(c, id);
            if (!oldCourse.equals(m.optString("course", ""))) continue;
            try {
                m.put("course", newCourse);
                Store.save(c, id, m);
                syncMeta(c, id, m);
                count++;
            } catch (Exception ignored) {}
        }
        return count;
    }

    static void deleteAudioOnly(Context c, JSONObject m) {
        if (m == null) return;
        Uri aUri = audioUri(m);
        if (aUri != null) deleteUri(c, aUri);
    }

    static void deleteTextOnly(Context c, JSONObject m) {
        if (m == null) return;
        Uri tUri = textUri(m);
        if (tUri != null) deleteUri(c, tUri);
    }

    static void deletePublic(Context c, JSONObject m) {
        deleteAudioOnly(c, m);
        deleteTextOnly(c, m);
    }

    /** Migrates any legacy recordings stored privately in files/recordings/ into Download/Umarell/. */
    static int migratePrivate(Context c, String skipId) {
        int moved = 0;
        File[] jsons = Store.recordings(c).listFiles((d, n) -> n.endsWith(".json"));
        if (jsons != null) {
            for (File jf : jsons) {
                String id = jf.getName().substring(0, jf.getName().length() - 5);
                if (id.equals(skipId) || id.startsWith("qa_") || RecordingService.isHidden(id)) continue;
                JSONObject m = Store.metadata(c, id);
                if (Subjects.LEGACY_NONE_NAME.equals(m.optString("course", ""))) {
                    try {
                        m.put("course", Subjects.NONE_NAME);
                        Store.save(c, id, m);
                        syncMeta(c, id, m);
                        moved++;
                    } catch (Exception ignored) {}
                }
            }
        }
        File[] wavs = Store.recordings(c).listFiles((d, n) -> n.endsWith(".wav"));
        if (wavs == null || wavs.length == 0) return moved;
        for (File f : wavs) {
            if (f.length() <= Wave.HEADER) continue;
            String id = f.getName().substring(0, f.getName().length() - 4);
            if (id.equals(skipId) || id.startsWith("qa_") || RecordingService.isHidden(id)) continue;
            JSONObject m = Store.metadata(c, id);
            if (!m.has("created")) continue;
            publish(c, id, m);
            if (!f.exists()) moved++;
        }
        return moved;
    }

    private static Uri writePublicAudio(Context c, File src, JSONObject m, String fileName, String mime) {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver cr = c.getContentResolver();
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
            cv.put(MediaStore.Downloads.MIME_TYPE, mime);
            cv.put(MediaStore.Downloads.RELATIVE_PATH, relativePath(m));
            cv.put(MediaStore.Downloads.IS_PENDING, 1);
            Uri uri = null;
            try {
                uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) return null;
                long copied = 0;
                try (FileInputStream in = new FileInputStream(src);
                     OutputStream out = cr.openOutputStream(uri, "w")) {
                    if (out == null) throw new IOException("Cannot open output stream");
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        out.write(buf, 0, n);
                        copied += n;
                    }
                    out.flush();
                }
                if (copied != src.length()) throw new IOException("Incomplete copy");
                ContentValues done = new ContentValues();
                done.put(MediaStore.Downloads.IS_PENDING, 0);
                cr.update(uri, done, null, null);
                return uri;
            } catch (Exception e) {
                android.util.Log.w("Umarell", "MediaStore audio publish failed", e);
                if (uri != null) deleteUri(c, uri);
                return null;
            }
        }
        return writeLegacyFile(c, m, fileName, out -> {
            try (FileInputStream in = new FileInputStream(src)) { Materials.copy(in, out); }
        });
    }

    private static Uri writeOrUpdatePublicText(Context c, JSONObject m, String base, String plain) {
        byte[] bytes = plain.getBytes(StandardCharsets.UTF_8);
        Uri existing = textUri(m);
        if (existing != null && exists(c, existing)) {
            if ("file".equals(existing.getScheme())) {
                File f = new File(existing.getPath());
                try {
                    Store.write(f, plain);
                    return existing;
                } catch (Exception ignored) {}
            } else {
                try (OutputStream out = c.getContentResolver().openOutputStream(existing, "wt")) {
                    if (out != null) {
                        out.write(bytes);
                        out.flush();
                        return existing;
                    }
                } catch (Exception e) {
                    android.util.Log.w("Umarell", "Text overwrite failed, recreating", e);
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver cr = c.getContentResolver();
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, base + ".txt");
            cv.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
            cv.put(MediaStore.Downloads.RELATIVE_PATH, relativePath(m));
            cv.put(MediaStore.Downloads.IS_PENDING, 1);
            Uri uri = null;
            try {
                uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) return null;
                try (OutputStream out = cr.openOutputStream(uri, "w")) {
                    if (out == null) throw new IOException("Cannot open text stream");
                    out.write(bytes);
                    out.flush();
                }
                ContentValues done = new ContentValues();
                done.put(MediaStore.Downloads.IS_PENDING, 0);
                cr.update(uri, done, null, null);
                return uri;
            } catch (Exception e) {
                android.util.Log.w("Umarell", "MediaStore text publish failed", e);
                if (uri != null) deleteUri(c, uri);
                return null;
            }
        }
        return writeLegacyFile(c, m, base + ".txt", out -> out.write(bytes));
    }

    private interface StreamWriter { void write(OutputStream out) throws IOException; }

    private static Uri writeLegacyFile(Context c, JSONObject m, String fileName, StreamWriter writer) {
        try {
            File ext = c.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
            if (ext == null) return null;
            String sub = relativePath(m).replace(Environment.DIRECTORY_DOWNLOADS + "/", "");
            File dir = new File(ext, sub);
            if (!dir.isDirectory() && !dir.mkdirs()) return null;
            int dot = fileName.lastIndexOf('.');
            String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
            String extPart = dot > 0 ? fileName.substring(dot) : "";
            File target = new File(dir, fileName);
            for (int i = 2; target.exists(); i++) target = new File(dir, stem + " (" + i + ")" + extPart);
            File tmp = new File(dir, "." + target.getName() + ".part");
            try {
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    writer.write(out);
                    out.flush();
                    out.getFD().sync();
                }
                Store.move(tmp, target);
                return Uri.fromFile(target);
            } finally {
                tmp.delete();
            }
        } catch (Exception e) {
            android.util.Log.w("Umarell", "Legacy external publish failed", e);
            return null;
        }
    }

    private static Uri moveOrRenameUri(Context c, Uri uri, String relPath, String displayName) {
        if ("file".equals(uri.getScheme())) {
            try {
                File oldFile = new File(uri.getPath());
                if (!oldFile.isFile()) return uri;
                File ext = c.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
                if (ext == null) return uri;
                String sub = relPath.replace(Environment.DIRECTORY_DOWNLOADS + "/", "");
                File dir = new File(ext, sub);
                if (!dir.isDirectory() && !dir.mkdirs()) return uri;
                File dst = new File(dir, displayName);
                if (dst.equals(oldFile)) return uri;
                int dot = displayName.lastIndexOf('.');
                String stem = dot > 0 ? displayName.substring(0, dot) : displayName;
                String extPart = dot > 0 ? displayName.substring(dot) : "";
                for (int i = 2; dst.exists(); i++) dst = new File(dir, stem + " (" + i + ")" + extPart);
                Store.move(oldFile, dst);
                return Uri.fromFile(dst);
            } catch (Exception e) {
                return uri;
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, displayName);
                cv.put(MediaStore.Downloads.RELATIVE_PATH, relPath);
                c.getContentResolver().update(uri, cv, null, null);
            } catch (Exception e) {
                android.util.Log.w("Umarell", "MediaStore rename/move failed", e);
            }
        }
        return uri;
    }

    private static void deleteUri(Context c, Uri uri) {
        try {
            if ("file".equals(uri.getScheme())) {
                String path = uri.getPath();
                if (path != null) new File(path).delete();
            } else {
                c.getContentResolver().delete(uri, null, null);
            }
        } catch (Exception ignored) {}
    }

    private static String queryDisplayName(Context c, Uri uri) {
        if ("file".equals(uri.getScheme())) {
            String path = uri.getPath();
            return path == null ? null : new File(path).getName();
        }
        try (Cursor cur = c.getContentResolver().query(uri,
                new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst() && !cur.isNull(0)) return cur.getString(0);
        } catch (Exception ignored) {}
        return null;
    }

    private PublicStore() {}
}
