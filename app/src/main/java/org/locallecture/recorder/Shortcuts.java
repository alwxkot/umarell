package org.locallecture.recorder;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import java.util.Arrays;

/** Dynamic localized launcher App Shortcuts (long-press on Umarell icon). */
final class Shortcuts {
    static final String ACTION_RECORD = "org.locallecture.recorder.action.SHORTCUT_RECORD";
    static final String ACTION_LATEST = "org.locallecture.recorder.action.SHORTCUT_LATEST";
    static final String ACTION_ARCHIVE = "org.locallecture.recorder.action.SHORTCUT_ARCHIVE";

    static void sync(Context c, boolean en) {
        if (c == null) return;
        try {
            ShortcutManager sm = c.getSystemService(ShortcutManager.class);
            if (sm == null) return;
            ComponentName host = AppIcon.activeComponent(c);
            ShortcutInfo rec = new ShortcutInfo.Builder(c, "sc_record")
                    .setActivity(host)
                    .setShortLabel(en ? "Start recording" : "Начать запись")
                    .setLongLabel(en ? "Start recording now" : "Начать новую запись")
                    .setIcon(Icon.createWithResource(c, R.drawable.ic_sc_record))
                    .setIntent(new Intent(c, MainActivity.class)
                            .setAction(ACTION_RECORD)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    .setRank(0)
                    .build();
            ShortcutInfo latest = new ShortcutInfo.Builder(c, "sc_latest")
                    .setActivity(host)
                    .setShortLabel(en ? "Latest recording" : "Последняя запись")
                    .setLongLabel(en ? "Open latest recording" : "Открыть последнюю запись")
                    .setIcon(Icon.createWithResource(c, R.drawable.ic_sc_latest))
                    .setIntent(new Intent(c, MainActivity.class)
                            .setAction(ACTION_LATEST)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    .setRank(1)
                    .build();
            ShortcutInfo arch = new ShortcutInfo.Builder(c, "sc_archive")
                    .setActivity(host)
                    .setShortLabel(en ? "Archive" : "Архив")
                    .setLongLabel(en ? "Open recordings archive" : "Открыть архив записей")
                    .setIcon(Icon.createWithResource(c, R.drawable.ic_sc_archive))
                    .setIntent(new Intent(c, MainActivity.class)
                            .setAction(ACTION_ARCHIVE)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    .setRank(2)
                    .build();
            sm.setDynamicShortcuts(Arrays.asList(rec, latest, arch));
        } catch (Exception ignored) {}
    }
}
