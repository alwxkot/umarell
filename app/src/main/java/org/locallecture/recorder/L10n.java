package org.locallecture.recorder;

import android.content.*;
import java.util.Locale;

/** Lightweight RU/EN UI localization with System / Russian / English override. */
final class L10n {
    static final String PREF_UI_LANG = "ui_lang";
    static final String MODE_SYSTEM = "system", MODE_RU = "ru", MODE_EN = "en";

    static String mode(SharedPreferences prefs) {
        if (prefs == null) return MODE_SYSTEM;
        String v = prefs.getString(PREF_UI_LANG, MODE_SYSTEM);
        return MODE_RU.equals(v) || MODE_EN.equals(v) ? v : MODE_SYSTEM;
    }

    static String mode(Context c) {
        return mode(c.getSharedPreferences("settings", Context.MODE_PRIVATE));
    }

    static void setMode(SharedPreferences prefs, String mode) {
        String v = MODE_RU.equals(mode) || MODE_EN.equals(mode) ? mode : MODE_SYSTEM;
        prefs.edit().putString(PREF_UI_LANG, v).apply();
    }

    static boolean isEn(SharedPreferences prefs) {
        String m = mode(prefs);
        if (MODE_EN.equals(m)) return true;
        if (MODE_RU.equals(m)) return false;
        return !"ru".equalsIgnoreCase(Locale.getDefault().getLanguage());
    }

    static boolean isEn(Context c) {
        return isEn(c.getSharedPreferences("settings", Context.MODE_PRIVATE));
    }

    static String t(Context c, String ru, String en) {
        return isEn(c) ? en : ru;
    }

    static String t(boolean en, String ru, String enStr) {
        return en ? enStr : ru;
    }

    static String modeLabel(SharedPreferences prefs) {
        boolean en = isEn(prefs);
        String m = mode(prefs);
        if (MODE_RU.equals(m)) return "Русский";
        if (MODE_EN.equals(m)) return "English";
        return en ? "System (English)" : "Системный (русский)";
    }

    static String shortModeLabel(SharedPreferences prefs) {
        boolean en = isEn(prefs);
        String m = mode(prefs);
        if (MODE_RU.equals(m)) return "Русский";
        if (MODE_EN.equals(m)) return "English";
        return en ? "System" : "Системный";
    }

    /** Localized display name for built-in topics without mutating stored folder keys. */
    static String topic(boolean en, String name) {
        if (!en || name == null) return name == null ? "" : name;
        if (Subjects.NONE_NAME.equals(name) || Subjects.LEGACY_NONE_NAME.equals(name)) return "No topic";
        if ("Заметки".equals(name)) return "Notes";
        if ("Встречи".equals(name)) return "Meetings";
        if (Subjects.CALLS_NAME.equals(name)) return "Calls";
        if (CallSync.UNKNOWN_SUBTOPIC.equals(name)) return "Unknown";
        return name;
    }

    private L10n() {}
}
