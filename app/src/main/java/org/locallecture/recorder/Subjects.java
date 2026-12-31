package org.locallecture.recorder;

import android.content.SharedPreferences;
import java.util.*;
import org.json.*;

final class Subjects {
    static final String NONE_ID = "none";
    static final String NONE_NAME = "Без темы";
    static final String CALLS_ID = "calls";
    static final String CALLS_NAME = "Звонки";
    static final String LEGACY_NONE_NAME = "Без предмета";
    private static final String KEY_LIST = "subjects_v2";
    private static final String KEY_SELECTED = "course_id";
    private static final String[] LEGACY_IDS = {"zhbk", "stroimeh", "ask", "tsp", NONE_ID};
    private static final String[] LEGACY_NAMES = {"ЖБК", "Строймех", "АСК", "ТСП", NONE_NAME};
    private static final String[] DEFAULT_IDS = {"notes", "meetings", NONE_ID};
    private static final String[] DEFAULT_NAMES = {"Заметки", "Встречи", NONE_NAME};

    static final class Item {
        final String id;
        String name;
        Item(String id, String name) { this.id = id; this.name = name; }
    }

    static boolean isSpecial(String id) {
        return NONE_ID.equals(id);
    }

    static String normalizeCourseName(String name) {
        if (name == null) return NONE_NAME;
        String s = name.trim();
        if (s.isEmpty() || LEGACY_NONE_NAME.equals(s) || "Авто (по словам)".equals(s)) return NONE_NAME;
        return s;
    }

    static List<Item> load(SharedPreferences prefs) {
        ensureMigrated(prefs);
        ArrayList<Item> list = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_LIST, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id", "").trim();
                String name = o.optString("name", "").trim();
                if (id.isEmpty() || name.isEmpty() || "auto".equals(id) || !seen.add(id)) continue;
                if (NONE_ID.equals(id)) name = NONE_NAME;
                list.add(new Item(id, name));
            }
        } catch (Exception ignored) {}
        if (!seen.contains(NONE_ID)) list.add(new Item(NONE_ID, NONE_NAME));
        return list;
    }

    private static void ensureMigrated(SharedPreferences prefs) {
        if (prefs.contains(KEY_LIST)) {
            if ("auto".equals(prefs.getString(KEY_SELECTED, ""))) {
                prefs.edit().putString(KEY_SELECTED, NONE_ID).apply();
            }
            return;
        }
        SharedPreferences.Editor ed = prefs.edit();
        boolean hasLegacy = prefs.contains("course");
        if (!hasLegacy) {
            for (int i = 0; i < LEGACY_IDS.length; i++) {
                if (prefs.contains("wordsru" + i) || prefs.contains("wordsen" + i)) { hasLegacy = true; break; }
            }
        }
        JSONArray arr = new JSONArray();
        if (hasLegacy) {
            for (int i = 0; i < LEGACY_IDS.length; i++) {
                String id = LEGACY_IDS[i];
                try { arr.put(new JSONObject().put("id", id).put("name", LEGACY_NAMES[i])); }
                catch (JSONException ignored) {}
            }
            int legacyCourse = prefs.getInt("course", 0);
            if (legacyCourse < 0 || legacyCourse >= LEGACY_IDS.length) legacyCourse = 0;
            ed.putString(KEY_SELECTED, LEGACY_IDS[legacyCourse]);
        } else {
            for (int i = 0; i < DEFAULT_IDS.length; i++) {
                try { arr.put(new JSONObject().put("id", DEFAULT_IDS[i]).put("name", DEFAULT_NAMES[i])); }
                catch (JSONException ignored) {}
            }
            ed.putString(KEY_SELECTED, NONE_ID);
        }
        ed.putString(KEY_LIST, arr.toString());
        ed.apply();
    }

    private static void saveList(SharedPreferences prefs, List<Item> items) {
        JSONArray arr = new JSONArray();
        for (Item item : items) {
            if ("auto".equals(item.id)) continue;
            try { arr.put(new JSONObject().put("id", item.id).put("name", item.name)); }
            catch (JSONException ignored) {}
        }
        prefs.edit().putString(KEY_LIST, arr.toString()).apply();
    }

    static Item selected(SharedPreferences prefs) {
        List<Item> list = load(prefs);
        String id = prefs.getString(KEY_SELECTED, NONE_ID);
        for (Item item : list) if (item.id.equals(id)) return item;
        Item fallback = list.get(0);
        prefs.edit().putString(KEY_SELECTED, fallback.id).apply();
        return fallback;
    }

    static void select(SharedPreferences prefs, String id) {
        prefs.edit().putString(KEY_SELECTED, id).apply();
    }

    static Item ensureCallsTopic(SharedPreferences prefs) {
        List<Item> list = load(prefs);
        for (Item item : list) {
            if (CALLS_ID.equals(item.id) || CALLS_NAME.equalsIgnoreCase(item.name)) return item;
        }
        Item created = new Item(CALLS_ID, CALLS_NAME);
        int insertAt = list.size();
        for (int i = 0; i < list.size(); i++) {
            if (NONE_ID.equals(list.get(i).id)) { insertAt = i; break; }
        }
        list.add(insertAt, created);
        saveList(prefs, list);
        return created;
    }

    static Item add(SharedPreferences prefs, String rawName) {
        String name = sanitizeName(rawName);
        if (name.isEmpty() || NONE_NAME.equalsIgnoreCase(name)) return null;
        List<Item> list = load(prefs);
        for (Item existing : list) {
            if (existing.name.equalsIgnoreCase(name)) {
                select(prefs, existing.id);
                return existing;
            }
        }
        Item created = new Item("s_" + UUID.randomUUID().toString().substring(0, 8), name);
        int insertAt = list.size();
        for (int i = 0; i < list.size(); i++) {
            if (NONE_ID.equals(list.get(i).id)) { insertAt = i; break; }
        }
        list.add(insertAt, created);
        saveList(prefs, list);
        select(prefs, created.id);
        return created;
    }

    static boolean rename(SharedPreferences prefs, String id, String rawName) {
        if (isSpecial(id)) return false;
        String name = sanitizeName(rawName);
        if (name.isEmpty() || NONE_NAME.equalsIgnoreCase(name)) return false;
        List<Item> list = load(prefs);
        for (Item item : list) {
            if (!item.id.equals(id) && item.name.equalsIgnoreCase(name)) return false;
        }
        for (Item item : list) {
            if (item.id.equals(id)) {
                item.name = name;
                saveList(prefs, list);
                return true;
            }
        }
        return false;
    }

    static boolean remove(SharedPreferences prefs, String id) {
        if (isSpecial(id)) return false;
        List<Item> list = load(prefs);
        boolean removed = false;
        Iterator<Item> it = list.iterator();
        while (it.hasNext()) {
            if (it.next().id.equals(id)) { it.remove(); removed = true; break; }
        }
        if (!removed) return false;
        saveList(prefs, list);
        SharedPreferences.Editor ed = prefs.edit();
        if (id.equals(prefs.getString(KEY_SELECTED, ""))) {
            ed.putString(KEY_SELECTED, list.get(0).id);
        }
        ed.apply();
        return true;
    }

    static List<String> archiveFilters(SharedPreferences prefs, Collection<JSONObject> metadata) {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (Item item : load(prefs)) names.add(item.name);
        if (metadata != null) {
            for (JSONObject m : metadata) {
                if (m == null) continue;
                names.add(normalizeCourseName(m.optString("course", "")));
            }
        }
        return new ArrayList<>(names);
    }

    private static String sanitizeName(String value) {
        if (value == null) return "";
        String s = value.replaceAll("[\\p{Cntrl}]+", " ").replaceAll("\\s+", " ").trim();
        if (s.length() > 48) s = s.substring(0, 48).trim();
        return s;
    }

    private Subjects() {}
}
