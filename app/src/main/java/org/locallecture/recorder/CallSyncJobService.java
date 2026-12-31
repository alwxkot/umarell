package org.locallecture.recorder;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.provider.MediaStore;
import java.util.*;

/**
 * Background JobService triggered by MediaStore audio changes (when a phone call finishes recording).
 * Transcribes new calls directly inside the job without calling startForegroundService from background.
 */
public final class CallSyncJobService extends JobService {
    private static final int JOB_ID = 701;
    private static final int MAX_BURST = 5;
    private volatile Thread worker;

    static void schedule(Context c) {
        if (!CallSync.isEnabled(c)) return;
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(c, CallSyncJobService.class))
                .addTriggerContentUri(new JobInfo.TriggerContentUri(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(5000L)
                .setTriggerContentMaxDelay(20000L)
                .build();
        try { js.schedule(job); } catch (Exception ignored) {}
    }

    static void cancel(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js != null) js.cancel(JOB_ID);
    }

    @Override public boolean onStartJob(JobParameters params) {
        if (!CallSync.isEnabled(this)) return false;
        if (RecordingService.isBusy()) {
            schedule(this);
            return false;
        }
        worker = new Thread(() -> {
            int imported = 0;
            String lastWho = "";
            try {
                List<CallSync.CallEntry> pending = CallSync.scanNew(this);
                int count = Math.min(MAX_BURST, pending.size());
                for (int i = 0; i < count; i++) {
                    if (Thread.interrupted() || RecordingService.isBusy()) break;
                    CallSync.CallEntry entry = pending.get(i);
                    try {
                        String id = CallSync.importOne(this, entry, pct -> {});
                        if (id == null) continue;
                        if (!RecordingService.isBusy()) {
                            RecordingService.currentId = id;
                            RecordingService.version++;
                        }
                        imported++;
                        lastWho = entry.parsed.title;
                    } catch (Throwable e) {
                        android.util.Log.w("Umarell", "Background call import failed: " + entry.name, e);
                    }
                }
                if (imported > 0 && !RecordingService.uiVisible) {
                    notifyCallsDone(imported, lastWho);
                }
            } finally {
                schedule(this);
                jobFinished(params, false);
            }
        }, "Umarell-callsync");
        worker.start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        Thread t = worker;
        if (t != null) t.interrupt();
        schedule(this);
        return false;
    }

    private void notifyCallsDone(int count, String lastWho) {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null) return;
            nm.createNotificationChannel(new NotificationChannel("lecture", L10n.t(this, "Запись и расшифровка", "Recording & transcription"), NotificationManager.IMPORTANCE_LOW));
            String msg = count == 1 ? L10n.t(this, "Звонок расшифрован · ", "Call transcribed · ") + lastWho : L10n.t(this, "Расшифровано звонков: ", "Calls transcribed: ") + count;
            Notification n = new Notification.Builder(this, "lecture")
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("Umarell")
                    .setContentText(msg)
                    .setContentIntent(PendingIntent.getActivity(this, 12,
                            new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                    .setAutoCancel(true).build();
            nm.notify(42, n);
        } catch (SecurityException ignored) {}
    }
}
