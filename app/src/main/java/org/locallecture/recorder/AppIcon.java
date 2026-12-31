package org.locallecture.recorder;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

/** Switches the launcher app icon between Material 3 Expressive and Nothing dot-matrix aliases. */
final class AppIcon {
    static final String PREF_ICON = "app_icon";
    static final String ICON_MATERIAL = "material";
    static final String ICON_NOTHING = "nothing";
    static final String ALIAS_MATERIAL = "org.locallecture.recorder.LauncherMaterial";
    static final String ALIAS_NOTHING = "org.locallecture.recorder.LauncherNothing";

    static String mode(SharedPreferences prefs) {
        if (prefs == null) return ICON_MATERIAL;
        String def = prefs.getString(Look.PREF_STYLE, Look.STYLE_MATERIAL);
        String v = prefs.getString(PREF_ICON, def);
        return ICON_NOTHING.equals(v) ? ICON_NOTHING : ICON_MATERIAL;
    }

    static ComponentName activeComponent(Context c) {
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        return new ComponentName(c, ICON_NOTHING.equals(mode(p)) ? ALIAS_NOTHING : ALIAS_MATERIAL);
    }

    static void apply(Context c, SharedPreferences prefs, String targetMode) {
        String normalized = ICON_NOTHING.equals(targetMode) ? ICON_NOTHING : ICON_MATERIAL;
        prefs.edit().putString(PREF_ICON, normalized).apply();
        try {
            PackageManager pm = c.getPackageManager();
            ComponentName mat = new ComponentName(c, ALIAS_MATERIAL);
            ComponentName noth = new ComponentName(c, ALIAS_NOTHING);
            boolean useNothing = ICON_NOTHING.equals(normalized);
            // Enable target FIRST so launcher always sees an active entry, then disable the other.
            pm.setComponentEnabledSetting(useNothing ? noth : mat,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
            pm.setComponentEnabledSetting(useNothing ? mat : noth,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
        } catch (Exception ignored) {}
        Shortcuts.sync(c, L10n.isEn(prefs));
    }
}
