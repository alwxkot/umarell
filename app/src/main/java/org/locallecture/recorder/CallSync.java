package org.locallecture.recorder;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.function.IntConsumer;
import java.util.regex.*;
import org.json.*;

/**
 * Watches a user-chosen call recording folder (e.g., vivo Recordings/Record/Call via SAF)
 * and transcribes new call recordings into topic "Звонки" with contact subtopics ("Мамуся", "Неизвестные", etc.).
 */
final class CallSync {
    static final String PREF_TREE_URI = "call_tree_uri";
    static final String PREF_ENABLED = "call_auto_enabled";
    static final String PREF_SEEN_KEYS = "call_seen_keys";
    static final String UNKNOWN_SUBTOPIC = "Неизвестные";
    static final Object SYNC_LOCK = new Object();
    static volatile String activeId = "";
    // Older builds stored "enabled" before the mode chooser even appeared.
    // A generation proves that a mode and its baseline were saved together.
    static final String PREF_CONFIRMATION = "call_confirmed_generation";

    private static final Pattern P_VIVO = Pattern.compile("^(.*?)[_\\-\\s]+(20\\d{6})[_\\-\\s]+(\\d{6})$");
    private static final Pattern P_DASH = Pattern.compile("^(.*?)[_\\-\\s]+(20\\d{2}-\\d{2}-\\d{2})[_\\-\\s]+(\\d{2}[-:]\\d{2}[-:]\\d{2})$");
    private static final Pattern P_SHORT = Pattern.compile("^(.*?)[_\\-\\s]+(\\d{6})[_\\-\\s]+(\\d{6})$");
    private static final Pattern P_COMPACT = Pattern.compile("^(.*?)[_\\-\\s]+(20\\d{12})$");
    private static final Pattern P_HAS_LETTER = Pattern.compile(".*\\p{L}.*");

    static final class ParsedCall {
        final String title;
        final String subtopic;
        final long createdMs;
        ParsedCall(String title, String subtopic, long createdMs) {
            this.title = title;
            this.subtopic = subtopic;
            this.createdMs = createdMs;
        }
    }

    static final class CallEntry {
        final Uri uri;
        final String name;
        final long size;
        final long lastModified;
        final String key;
        String generation;
        final ParsedCall parsed;
        CallEntry(Uri uri, String name, long size, long lastModified, ParsedCall parsed) {
            this.uri = uri;
            this.name = name;
            this.size = size;
            this.lastModified = lastModified;
            this.key = name + "|" + size;
            this.parsed = parsed;
        }
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context c) {
        SharedPreferences p = prefs(c);
        return p.getBoolean(PREF_ENABLED, false) && !p.getString(PREF_TREE_URI, "").isEmpty()
                && !p.getString(PREF_CONFIRMATION, "").isEmpty() && p.contains(PREF_SEEN_KEYS);
    }

    static boolean needsConfirmation(Context c) {
        return prefs(c).getBoolean(PREF_ENABLED, false) && treeUri(c) != null && !isEnabled(c);
    }

    static Uri treeUri(Context c) {
        String s = prefs(c).getString(PREF_TREE_URI, "");
        return s.isEmpty() ? null : Uri.parse(s);
    }

    static String folderLabel(Context c) {
        return folderLabel(treeUri(c));
    }

    static String folderLabel(Uri u) {
        if (u == null) return "";
        try {
            String docId = DocumentsContract.getTreeDocumentId(u);
            if (docId != null) {
                int colon = docId.indexOf(':');
                return colon >= 0 ? docId.substring(colon + 1) : docId;
            }
        } catch (Exception ignored) {}
        return u.getLastPathSegment() == null ? "Выбранная папка" : u.getLastPathSegment();
    }

    static void disable(Context c) {
        prefs(c).edit().putBoolean(PREF_ENABLED, false).remove(PREF_CONFIRMATION).apply();
        CallSyncJobService.cancel(c);
    }

    static ParsedCall parseCallFile(String fileName, long lastModified) {
        String stem = fileName == null ? "" : fileName.replaceFirst("\\.[^.]+$", "").trim();
        long created = lastModified > 0 ? lastModified : System.currentTimeMillis();
        String who = stem;

        Matcher m;
        if ((m = P_VIVO.matcher(stem)).matches()) {
            who = m.group(1);
            created = parseDate(m.group(2) + "_" + m.group(3), "yyyyMMdd_HHmmss", created);
        } else if ((m = P_DASH.matcher(stem)).matches()) {
            who = m.group(1);
            created = parseDate(m.group(2) + "_" + m.group(3).replace(':', '-'), "yyyy-MM-dd_HH-mm-ss", created);
        } else if ((m = P_SHORT.matcher(stem)).matches()) {
            who = m.group(1);
            created = parseDate("20" + m.group(2) + "_" + m.group(3), "yyyyMMdd_HHmmss", created);
        } else if ((m = P_COMPACT.matcher(stem)).matches()) {
            who = m.group(1);
            created = parseDate(m.group(2), "yyyyMMddHHmmss", created);
        }

        who = who.replaceFirst("(?iu)^(Call\\s+recording|Запись\\s+звонка|Входящий|Исходящий|Incoming|Outgoing)[\\s_\\-:]+", "");
        who = who.replaceAll("^[\\s_\\-]+|[\\s_\\-]+$", "").trim();
        int at = who.indexOf('@');
        if (at > 0) who = who.substring(0, at).trim();

        boolean knownContact = P_HAS_LETTER.matcher(who).matches()
                && !who.equalsIgnoreCase("unknown")
                && !who.equalsIgnoreCase("private")
                && !who.equalsIgnoreCase("неизвестный")
                && !who.equalsIgnoreCase("неизвестный номер")
                && !who.equalsIgnoreCase("скрытый номер")
                && !who.equalsIgnoreCase("call");

        if (knownContact) {
            String cleanWho = who.replaceAll("\\s+", " ").trim();
            return new ParsedCall(cleanWho, cleanWho, created);
        }
        String numTitle = who.isEmpty() ? "Неизвестный номер" : who;
        return new ParsedCall(numTitle, UNKNOWN_SUBTOPIC, created);
    }

    private static long parseDate(String value, String pattern, long fallback) {
        try {
            SimpleDateFormat fmt = new SimpleDateFormat(pattern, Locale.US);
            fmt.setLenient(false);
            Date d = fmt.parse(value);
            if (d != null) return d.getTime();
        } catch (Exception ignored) {}
        return fallback;
    }

    private static boolean isAudioFile(String name, String mime) {
        if (mime != null && mime.startsWith("audio/")) return true;
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".m4a") || lower.endsWith(".mp3") || lower.endsWith(".wav")
                || lower.endsWith(".amr") || lower.endsWith(".aac") || lower.endsWith(".ogg")
                || lower.endsWith(".3gp") || lower.endsWith(".opus") || lower.endsWith(".flac");
    }

    /** Preview uses the picker's temporary read grant. Never treat a failed query as an empty folder. */
    static List<CallEntry> listFromTree(Context c, Uri tree, boolean baseline) throws IOException {
        ArrayList<CallEntry> out = new ArrayList<>();
        if (tree == null) throw new IOException("Сначала выбери папку звонков");
        try {
            String rootId = DocumentsContract.getTreeDocumentId(tree);
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId);
            String[] cols = {
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
            };
            long now = System.currentTimeMillis();
            try (Cursor cur = c.getContentResolver().query(children, cols, null, null, null)) {
                if (cur == null || cur.getExtras().getBoolean(DocumentsContract.EXTRA_LOADING, false))
                    throw new IOException("Папка ещё не загружена");
                while (cur.moveToNext()) {
                    String docId = cur.getString(0);
                    String name = cur.getString(1);
                    String mime = cur.getString(2);
                    long size = cur.isNull(3) ? 0 : cur.getLong(3);
                    long mod = cur.isNull(4) ? 0 : cur.getLong(4);
                    if (docId == null || name == null) continue;
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) continue;
                    if (!isAudioFile(name, mime)) continue;
                    if (!baseline && (size < 1024 || (mod > 0 && now - mod < 4000L))) continue;
                    Uri docUri = DocumentsContract.buildDocumentUriUsingTree(tree, docId);
                    out.add(new CallEntry(docUri, name, size, mod, parseCallFile(name, mod)));
                }
            }
        } catch (Exception e) {
            throw new IOException("Не удалось прочитать папку. Проверь доступ и выбери её снова.", e);
        }
        out.sort(Comparator.comparingLong((CallEntry e) -> e.parsed.createdMs).reversed()
                .thenComparing(e -> e.uri.toString()));
        return out;
    }

    private static Set<String> loadSeen(Context c) throws JSONException {
        Set<String> set = new LinkedHashSet<>();
        JSONArray arr = new JSONArray(prefs(c).getString(PREF_SEEN_KEYS, ""));
        for (int i = 0; i < arr.length(); i++) set.add(arr.getString(i));
        return set;
    }

    /** Keep the selection, exclusions and enabled flag in one preference transaction.
     * A truncated baseline would silently re-import old calls from large folders. */
    static void confirm(SharedPreferences p, Uri tree, List<CallEntry> all, int recent) {
        if (recent < 0 || recent > all.size()) throw new IllegalArgumentException("Неверное количество записей");
        JSONArray excluded = new JSONArray();
        for (int i = recent; i < all.size(); i++) excluded.put(all.get(i).uri.toString());
        p.edit().putString(PREF_TREE_URI, tree.toString())
                .putString(PREF_SEEN_KEYS, excluded.toString())
                .putString(PREF_CONFIRMATION, UUID.randomUUID().toString())
                .putBoolean(PREF_ENABLED, true).apply();
    }

    static void configure(Context c, Uri tree, List<CallEntry> preview, int recent, boolean newGrant) throws IOException {
        synchronized (SYNC_LOCK) {
            List<CallEntry> all = listFromTree(c, tree, true);
            if (recent > 0) {
                boolean changed = all.size() != preview.size();
                for (int i = 0; !changed && i < recent; i++)
                    changed = !all.get(i).uri.equals(preview.get(i).uri);
                if (changed) throw new IOException("Список звонков изменился. Выбери режим ещё раз.");
            }
            if (newGrant) {
                try {
                    c.getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (SecurityException e) {
                    throw new IOException("Не удалось сохранить доступ к папке. Выбери её снова.", e);
                }
            }
            SharedPreferences p = prefs(c);
            confirm(p, tree, all, recent);
            Subjects.ensureCallsTopic(p);
        }
        CallSyncJobService.schedule(c);
    }

    static List<CallEntry> scanNew(Context c) {
        List<CallEntry> pending = new ArrayList<>();
        String token = prefs(c).getString(PREF_CONFIRMATION, "");
        if (!isEnabled(c)) return pending;
        try {
            Set<String> seen = loadSeen(c);
            for (CallEntry e : listFromTree(c, treeUri(c), false)) {
                if (seen.contains(e.uri.toString())) continue;
                e.generation = token;
                pending.add(e);
            }
            if (!token.equals(prefs(c).getString(PREF_CONFIRMATION, ""))) pending.clear();
        } catch (IOException | JSONException e) {
            android.util.Log.w("Umarell", "Cannot read call folder or history", e);
            pending.clear();
        }
        return pending;
    }

    /** Decodes, transcribes, and publishes one call recording into topic "Звонки" / <subtopic>. */
    static String importOne(Context c, CallEntry entry, IntConsumer progress) throws Exception {
        synchronized (SYNC_LOCK) {
            SharedPreferences p = prefs(c);
            if (!isEnabled(c) || !p.getString(PREF_CONFIRMATION, "").equals(entry.generation)) return null;
            Set<String> seen = loadSeen(c);
            if (seen.contains(entry.uri.toString())) return null;
            Subjects.ensureCallsTopic(p);
            String lang = p.getString("language", "ru");
            String id = Store.newId();
            activeId = id;
            JSONObject m = new JSONObject()
                    .put("created", entry.parsed.createdMs)
                    .put("title", entry.parsed.title)
                    .put("course", Subjects.CALLS_NAME)
                    .put("subtopic", entry.parsed.subtopic)
                    .put("language", lang)
                    .put("sourceCallKey", entry.key);
            boolean ok = false;
            try {
                Store.save(c, id, m);
                AudioImport.decode(c, entry.uri, Store.file(c, id, ".wav"), pct -> progress.accept(pct / 4));
                Transcribe.run(c, id, m, pct -> progress.accept(25 + (pct * 75) / 100));
                PublicStore.publish(c, id, m);
                seen.add(entry.uri.toString());
                p.edit().putString(PREF_SEEN_KEYS, new JSONArray(seen).toString()).apply();
                ok = true;
                return id;
            } catch (Throwable e) {
                if (!ok) {
                    try { Materials.delete(c, id); } catch (Exception ignored) {}
                }
                if (e instanceof Exception) throw (Exception) e;
                throw new IOException(e);
            } finally {
                activeId = "";
            }
        }
    }

    private CallSync() {}
}
