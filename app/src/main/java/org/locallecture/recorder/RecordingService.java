package org.locallecture.recorder;

import android.annotation.SuppressLint;
import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.graphics.*;
import android.graphics.drawable.Icon;
import android.media.*;
import android.media.session.*;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.util.*;
import org.json.JSONObject;

/**
 * Decoupled microphone capture + FIFO background transcription queue.
 * Starting a new recording cooperatively pauses background transcription (zero CPU contention)
 * and automatically resumes the queue the moment the microphone stops.
 */
public final class RecordingService extends Service {
    static final String START="record", STOP="stop", PAUSE="pause", MARK="mark", RETRY="retry", IMPORT="import", SYNC_CALLS="sync_calls";
    private static final String TRANSCRIBE_READY="transcribe_ready";
    static final int IDLE=0, RECORDING=1, TRANSCRIBING=2, IMPORTING=3, CALL_SYNC=4;

    static volatile int phase=IDLE, workPhase=IDLE;
    static volatile boolean recording, paused, uiVisible;
    static volatile String status="", recordStatus="", workStatus="", currentId="", recordingId="", processingId="", currentCourse="", preview="", latestMark="";
    static volatile long recorded, version;
    static volatile int percent, workPercent, queuedCount, photoCount;
    static final LiveWaveform waveform = new LiveWaveform();

    private static final String CHANNEL="lecture";
    private static final int NOTICE=41, DONE_NOTICE=42;
    private static final Object queueLock=new Object();
    private static final Set<String> hiddenIds=Collections.synchronizedSet(new HashSet<>());
    private static volatile Thread activeWorker;

    private static final class Job {
        final String action, id, title, course, language;
        final Uri uri;
        final int limit;
        final boolean hideUntilDone;
        Job(String action, String id, String title, String course, String language, Uri uri, int limit, boolean hideUntilDone) {
            this.action=action; this.id=id; this.title=title; this.course=course; this.language=language;
            this.uri=uri; this.limit=limit; this.hideUntilDone=hideUntilDone;
        }
    }

    private final ArrayDeque<Job> queue=new ArrayDeque<>();
    private volatile boolean stopping, cancelCallSync;
    private volatile AudioRecord mic;
    private volatile Thread recordThread, workerThread;
    private final Object lockGuard=new Object();
    private PowerManager.WakeLock lock;
    private AudioFocusRequest focusReq;
    private MediaSession mediaSession;
    private Bitmap mediaArt;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private long lastNotify;
    private int latestStart;
    private String lastFinishedId="", lastWorkMsg="";

    static boolean isRecording(){return recording;}
    static boolean isProcessing(){return workPhase!=IDLE||queuedCount>0;}
    static boolean isBusy(){return recording||workPhase!=IDLE||queuedCount>0;}
    static int pendingCount(){return (workPhase!=IDLE?1:0)+queuedCount;}
    static boolean isHidden(String id){
        return id!=null&&!id.isEmpty()&&(id.equals(recordingId)||hiddenIds.contains(id));
    }
    static void notePhotoSaved(String id){
        if(recording&&id!=null&&id.equals(recordingId))photoCount++;
    }
    static void syncPhotoCount(Context c,String id){
        if(recording&&id!=null&&id.equals(recordingId))photoCount=Materials.photos(c,id).size();
    }
    private String tr(String ru,String en){return L10n.t(this,ru,en);}
    static String activeBannerText(Context c){
        if(workPhase!=IDLE){
            String s=workStatus;
            return s!=null&&!s.isEmpty()?s:L10n.t(c,"Обработка…","Processing…");
        }
        int q=queuedCount;
        return q>0?L10n.t(c,"В очереди на расшифровку: "+q,"Queued for transcription: "+q):"";
    }
    static String activeBannerText(){
        if(workPhase!=IDLE){
            String s=workStatus;
            return s!=null&&!s.isEmpty()?s:"Обработка…";
        }
        int q=queuedCount;
        return q>0?"В очереди на расшифровку: "+q:"";
    }
    /** Cooperatively yields background worker while live microphone capture is running. */
    static void pauseIfRecording() throws InterruptedException {
        if(!recording||Thread.currentThread()!=activeWorker)return;
        synchronized(queueLock){
            while(recording){
                if(Thread.interrupted())throw new InterruptedException();
                queueLock.wait(400);
            }
        }
    }

    @Override public void onCreate(){
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL,tr("Запись и расшифровка","Recording & transcription"),NotificationManager.IMPORTANCE_LOW));
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId){
        latestStart=startId;
        if(intent==null)return START_NOT_STICKY;
        String action=intent.getAction();
        if(recording&&!stopping){
            if(STOP.equals(action)){triggerStop();return START_NOT_STICKY;}
            if(PAUSE.equals(action)){togglePause();return START_NOT_STICKY;}
            if(MARK.equals(action)){addMark();return START_NOT_STICKY;}
            if(START.equals(action))return START_NOT_STICKY;
        }
        if(!recording&&workPhase==CALL_SYNC&&STOP.equals(action)){
            cancelCallSync=true;
            workStatus=tr("Останавливаю очередь…","Stopping queue…");
            syncPublicState();
            notifyState(false);
            Thread t=workerThread;if(t!=null)t.interrupt();
            return START_NOT_STICKY;
        }
        if(START.equals(action)){
            if(recording)return START_NOT_STICKY;
            startRecording(intent);
            return START_NOT_STICKY;
        }
        if(IMPORT.equals(action)||RETRY.equals(action)||SYNC_CALLS.equals(action)){
            enqueueIntentJob(intent,action);
            return START_NOT_STICKY;
        }
        if(!isBusy())stopSelf(startId);
        return START_NOT_STICKY;
    }

    private void startRecording(Intent intent){
        String id=Store.newId();
        String c=intent.getStringExtra("course");
        String title=intent.getStringExtra("title");
        String lang=intent.getStringExtra("language");
        stopping=paused=false;
        preview=latestMark="";
        recorded=0;
        photoCount=0;
        waveform.reset();
        currentCourse=Subjects.normalizeCourseName(c);
        recordingId=id;
        hiddenIds.add(id);
        recordStatus=tr("Запускаю микрофон","Starting microphone");
        recording=true;
        syncPublicState();
        try{
            startMediaSession();
            ensureLock();
            transitionForeground();
            Thread t=new Thread(()->runCapture(id,title,currentCourse,lang),"Umarell-mic");
            recordThread=t;
            t.start();
        }catch(Exception e){
            recording=false;
            recordingId="";
            hiddenIds.remove(id);
            recordThread=null;
            wakeQueue();
            String msg=tr("Не удалось начать. ","Failed to start. ")+reason(e);
            if(isProcessing()){
                recordStatus=msg;
                releaseMediaSession();
                syncPublicState();
                transitionForeground();
                version++;
            }else{
                finishAll(msg);
            }
        }
    }

    private void enqueueIntentJob(Intent intent,String action){
        Job job;
        synchronized(queueLock){
            if(SYNC_CALLS.equals(action)){
                if(workPhase==CALL_SYNC)return;
                for(Job q:queue)if(SYNC_CALLS.equals(q.action))return;
                job=new Job(SYNC_CALLS,"","","","",null,intent.getIntExtra("limit",0),false);
            }else if(RETRY.equals(action)){
                String id=intent.getStringExtra("id");
                if(id==null||id.isEmpty())return;
                if(id.equals(processingId)||id.equals(recordingId))return;
                for(Job q:queue)if(id.equals(q.id))return;
                job=new Job(RETRY,id,intent.getStringExtra("title"),
                        Subjects.normalizeCourseName(intent.getStringExtra("course")),
                        intent.getStringExtra("language"),null,0,false);
            }else{
                String id=Store.newId();
                Uri src=intent.getData();
                if(src==null){
                    String raw=intent.getStringExtra("uri");
                    if(raw!=null&&!raw.isEmpty())src=Uri.parse(raw);
                }
                hiddenIds.add(id);
                job=new Job(IMPORT,id,intent.getStringExtra("title"),
                        Subjects.normalizeCourseName(intent.getStringExtra("course")),
                        intent.getStringExtra("language"),src,0,true);
            }
            queue.addLast(job);
            queuedCount=queue.size();
        }
        try{
            ensureLock();
            if(!recording){
                if(workPhase==IDLE){
                    workPhase=SYNC_CALLS.equals(action)?CALL_SYNC:IMPORT.equals(action)?IMPORTING:TRANSCRIBING;
                    processingId=job.id;
                    workPercent=0;
                    int rest=Math.max(0,queuedCount-1);
                    String initBase=SYNC_CALLS.equals(action)?tr("Проверяю звонки…","Checking calls…"):IMPORT.equals(action)?tr("Импорт аудио","Importing audio"):tr("Подготовка модели","Loading model");
                    workStatus=rest>0?initBase+tr(" · в очереди "," · queued ")+rest:initBase;
                    syncPublicState();
                    foreground();
                }else{
                    refreshWorkStatusQueue();
                    notifyState(false);
                }
            }
            ensureWorkerStarted();
        }catch(Exception e){
            if(job.hideUntilDone)hiddenIds.remove(job.id);
            synchronized(queueLock){queue.remove(job);queuedCount=queue.size();}
            if(!isBusy())finishAll(tr("Не удалось начать. ","Failed to start. ")+reason(e));
        }
    }

    private void runCapture(String id,String title,String course,String language){
        String captureError=null;
        JSONObject m=new JSONObject();
        try{
            m.put("created",System.currentTimeMillis())
                    .put("title",title==null||title.isEmpty()?"Запись":title)
                    .put("course",course)
                    .put("language",language==null||language.isEmpty()?"ru":language);
            Store.save(this,id,m);
            capture(id,m);
        }catch(Throwable e){
            captureError=reason(e);
        }
        File wav=Store.file(this,id,".wav");
        boolean hasAudio=wav.length()>Wave.HEADER;
        if(hasAudio){
            Job job=new Job(TRANSCRIBE_READY,id,m.optString("title","Запись"),course,m.optString("language","ru"),null,0,true);
            synchronized(queueLock){
                queue.addLast(job);
                queuedCount=queue.size();
            }
        }else{
            hiddenIds.remove(id);
            Store.file(this,id,".json").delete();
            wav.delete();
            Store.file(this,id,".marks").delete();
            Store.file(this,id,".photos").delete();
        }
        final String err=captureError;
        ui.post(()->onCaptureFinished(hasAudio,err));
    }

    private void onCaptureFinished(boolean enqueued,String captureError){
        recording=false;
        stopping=false;
        paused=false;
        recordingId="";
        recordThread=null;
        releaseMediaSession();
        boolean hasWork;
        synchronized(queueLock){
            hasWork=workPhase!=IDLE||!queue.isEmpty();
            queueLock.notifyAll();
        }
        if(hasWork){
            if(workPhase==IDLE){
                workPhase=TRANSCRIBING;
                workPercent=0;
                int rest=Math.max(0,queuedCount-1);
                String base=tr("Подготовка модели","Loading model");
                workStatus=rest>0?base+tr(" · в очереди "," · queued ")+rest:base;
            }else{
                refreshWorkStatusQueue();
            }
            syncPublicState();
            transitionForeground();
            ensureWorkerStarted();
        }else{
            String msg=captureError!=null?captureError:(enqueued?tr("Сохранено","Saved"):tr("Запись пустая","Empty recording"));
            finishAll(msg);
        }
    }

    private void ensureWorkerStarted(){
        synchronized(queueLock){
            if(workerThread!=null&&workerThread.isAlive())return;
            Thread t=new Thread(this::workerLoop,"Umarell-worker");
            workerThread=t;
            activeWorker=t;
            t.start();
        }
    }

    private void wakeQueue(){
        synchronized(queueLock){queueLock.notifyAll();}
    }

    private void workerLoop(){
        try{
            while(true){
                Job job;
                synchronized(queueLock){
                    while(recording&&!queue.isEmpty()){
                        try{queueLock.wait(400);}catch(InterruptedException ie){return;}
                    }
                    job=queue.pollFirst();
                    queuedCount=queue.size();
                    if(job==null){
                        workPhase=IDLE;
                        processingId="";
                        workPercent=0;
                        workStatus="";
                        workerThread=null;
                        if(activeWorker==Thread.currentThread())activeWorker=null;
                        break;
                    }
                    cancelCallSync=false;
                    processingId=job.id;
                    workPercent=0;
                    workPhase=SYNC_CALLS.equals(job.action)?CALL_SYNC:IMPORT.equals(job.action)?IMPORTING:TRANSCRIBING;
                    workStatus=withQueue(SYNC_CALLS.equals(job.action)?tr("Проверяю звонки…","Checking calls…"):IMPORT.equals(job.action)?tr("Импорт аудио","Importing audio"):tr("Подготовка модели","Loading model"));
                }
                syncPublicState();
                if(!recording)notifyState(false);

                String msg;
                if(SYNC_CALLS.equals(job.action)){
                    msg=runCallSyncJob(job);
                }else{
                    msg=runAudioJob(job);
                }
                lastWorkMsg=msg;
                syncPublicState();
                version++;
                if(!recording)notifyState(false);
            }
        }finally{
            synchronized(queueLock){
                if(activeWorker==Thread.currentThread())activeWorker=null;
                if(workerThread==Thread.currentThread())workerThread=null;
                if(queue.isEmpty()){
                    workPhase=IDLE;
                    processingId="";
                    workPercent=0;
                }
            }
            String finalMsg=lastWorkMsg.isEmpty()?tr("Готово","Done"):lastWorkMsg;
            ui.post(()->finishAll(finalMsg));
        }
    }

    private String runCallSyncJob(Job job){
        int done=0, failed=0;
        String lastId="";
        try{
            List<CallSync.CallEntry> pending=CallSync.scanNew(this);
            int total=job.limit>0?Math.min(job.limit,pending.size()):pending.size();
            for(int idx=0;idx<total;idx++){
                if(cancelCallSync||Thread.interrupted())break;
                pauseIfRecording();
                CallSync.CallEntry entry=pending.get(idx);
                final int num=idx+1;
                final int all=total;
                final String who=entry.parsed.title;
                workPercent=0;
                String callWord=tr("Звонок ","Call ");
                workStatus=withQueue(callWord+num+"/"+all+" · "+who);
                syncPublicState();
                if(!recording)notifyState(false);
                try{
                    String createdId=CallSync.importOne(this,entry,pct->{
                        workPercent=Math.min(100,pct);
                        workStatus=withQueue(callWord+num+"/"+all+" · "+who+" · "+workPercent+"%");
                        syncPublicState();
                        if(!recording&&SystemClock.elapsedRealtime()-lastNotify>1300)notifyState(false);
                    });
                    if(createdId!=null){lastId=createdId;lastFinishedId=createdId;done++;version++;}
                }catch(InterruptedException ie){
                    break;
                }catch(Throwable e){
                    android.util.Log.w("Umarell","Call import failed: "+entry.name,e);
                    failed++;
                }
            }
        }catch(InterruptedException ignored){
        }catch(Throwable e){
            android.util.Log.w("Umarell","Call sync failed",e);
        }
        String msg;
        if(done==0&&failed==0)msg=tr("Новых звонков нет","No new calls");
        else if(cancelCallSync)msg=tr("Остановлено · расшифровано звонков: ","Stopped · calls transcribed: ")+done;
        else if(done==1&&failed==0)msg=tr("Звонок расшифрован","Call transcribed");
        else msg=tr("Расшифровано звонков: ","Calls transcribed: ")+done+(failed>0?tr(" (ошибок: "," (errors: ")+failed+")":"");
        if(!lastId.isEmpty())lastFinishedId=lastId;
        return msg;
    }

    private String runAudioJob(Job job){
        String id=job.id;
        String message;
        JSONObject m=null;
        try{
            pauseIfRecording();
            boolean retry=RETRY.equals(job.action);
            boolean ready=TRANSCRIBE_READY.equals(job.action);
            if(ready){
                m=Store.metadata(this,id);
            }else if(retry){
                m=Store.metadata(this,id);
                String oldCourse=m.optString("course","");
                String chosenCourse=Subjects.normalizeCourseName(job.course);
                m.put("course",chosenCourse).put("language",job.language==null||job.language.isEmpty()?"ru":job.language);
                m.remove("context");
                Store.save(this,id,m);
                if(!oldCourse.equals(chosenCourse))PublicStore.syncMeta(this,id,m);
            }else{
                m=new JSONObject();
                m.put("created",System.currentTimeMillis())
                        .put("title",job.title==null||job.title.isEmpty()?"Импорт":job.title)
                        .put("course",Subjects.normalizeCourseName(job.course))
                        .put("language",job.language==null||job.language.isEmpty()?"ru":job.language);
                Store.save(this,id,m);
                AudioImport.decode(this,job.uri,Store.file(this,id,".wav"),this::progress);
            }
            pauseIfRecording();
            workPhase=TRANSCRIBING;
            workPercent=0;
            workStatus=withQueue(tr("Подготовка модели","Loading model"));
            syncPublicState();
            if(!recording)notifyState(false);
            int words=Transcribe.run(this,id,m,this::progress);
            PublicStore.publish(this,id,m);
            lastFinishedId=id;
            message=words>0?tr("Расшифровка готова","Transcript ready"):tr("Речь не распознана. Аудио сохранено.","No speech detected. Audio saved.");
        }catch(Throwable e){
            boolean saved=PublicStore.hasAudio(this,id,m);
            if(saved&&Store.file(this,id,".wav").length()>Wave.HEADER){
                PublicStore.publish(this,id,m);
            }
            message=(saved?tr("Аудио сохранено. ","Audio saved. "):"")+reason(e);
            if(!saved&&!RETRY.equals(job.action)){
                Store.file(this,id,".json").delete();
                Store.file(this,id,".wav").delete();
            }else if(saved){
                lastFinishedId=id;
            }
        }finally{
            if(job.hideUntilDone)hiddenIds.remove(id);
        }
        return message;
    }

    private String withQueue(String base){
        int q=queuedCount;
        return q>0?base+tr(" · в очереди "," · queued ")+q:base;
    }

    private void refreshWorkStatusQueue(){
        String base=workStatus==null?"":workStatus;
        int idx=base.indexOf(" · в очереди ");
        if(idx<0)idx=base.indexOf(" · queued ");
        if(idx>=0)base=base.substring(0,idx);
        if(!base.isEmpty())workStatus=withQueue(base);
        syncPublicState();
    }

    private void syncPublicState(){
        if(recording){
            phase=RECORDING;
            currentId=recordingId;
            status=recordStatus;
        }else if(workPhase!=IDLE){
            phase=workPhase;
            currentId=processingId.isEmpty()?lastFinishedId:processingId;
            status=workStatus;
            percent=workPercent;
        }else{
            phase=IDLE;
            if(!lastFinishedId.isEmpty())currentId=lastFinishedId;
            if(!lastWorkMsg.isEmpty())status=lastWorkMsg;
            percent=0;
        }
    }

    static String reason(Throwable e){
        String s=e.getMessage();
        return s!=null&&!s.isEmpty()?s:"Не удалось завершить операцию ("+e.getClass().getSimpleName()+")";
    }

    private void ensureLock(){
        synchronized(lockGuard){
            if(lock!=null&&lock.isHeld())return;
            lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Umarell:audio");
            lock.setReferenceCounted(false);
            lock.acquire(6*3600000L);
        }
    }

    private void releaseLock(){
        synchronized(lockGuard){
            if(lock!=null&&lock.isHeld()){
                try{lock.release();}catch(RuntimeException ignored){}
            }
            lock=null;
        }
    }

    static void clearDoneNotice(Context c){
        try{c.getSystemService(NotificationManager.class).cancel(DONE_NOTICE);}catch(Exception ignored){}
    }

    private void triggerStop(){
        if(!recording||stopping)return;
        stopping=true;
        recordStatus=tr("Сохраняю аудио","Saving audio");
        syncPublicState();
        AudioRecord r=mic;
        if(r!=null)try{r.stop();}catch(IllegalStateException ignored){}
    }

    private void togglePause(){
        if(!recording||stopping)return;
        paused=!paused;
        recordStatus=paused?tr("Пауза · ","Paused · ")+Store.time(recorded):tr("Идёт запись","Recording");
        syncPublicState();
        updateMediaSession();
        notifyState(true);
    }

    private void addMark(){
        if(!recording||stopping)return;
        String id=recordingId;
        if(id==null||id.isEmpty())return;
        String mark=Store.time(recorded);
        try(FileWriter out=new FileWriter(Store.file(this,id,".marks"),true)){
            out.write(mark+"\n");latestMark=mark;
            recordStatus=(paused?tr("Пауза · ","Paused · "):tr("Идёт запись · ","Recording · "))+tr("метка ","mark ")+mark;
        }catch(IOException e){recordStatus=tr("Не удалось сохранить метку","Failed to save mark");}
        syncPublicState();
        updateMediaSession();
        notifyState(true);
    }

    private Bitmap coverArt(){
        if(mediaArt!=null&&!mediaArt.isRecycled())return mediaArt;
        Bitmap bmp=Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(bmp);
        c.drawColor(0xFF111113);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(11f);
        p.setColor(0xFFF6F5F2);
        float[][] bars={{44,88,104},{62,64,128},{80,78,114},{114,68,124},{132,84,108},{150,90,102}};
        for(float[] bar:bars)c.drawLine(bar[0],bar[1],bar[0],bar[2],p);
        p.setColor(0xFFFF3927);
        c.drawLine(97,46,97,146,p);
        mediaArt=bmp;
        return bmp;
    }

    private String recordingSubtitle(){
        String t=Store.time(recorded);
        if(paused)return tr("Пауза · ","Paused · ")+t+(latestMark.isEmpty()?"":tr(" · метка "," · mark ")+latestMark);
        if(!latestMark.isEmpty())return t+tr(" · метка "," · mark ")+latestMark;
        if(!currentCourse.isEmpty()&&!Subjects.NONE_NAME.equals(currentCourse))
            return L10n.topic(L10n.isEn(this),currentCourse)+" · "+t;
        return tr("Идёт запись · ","Recording · ")+t;
    }

    private void startMediaSession(){
        releaseMediaSession();
        MediaSession ms=new MediaSession(this,"Umarell");
        ms.setCallback(new MediaSession.Callback(){
            @Override public void onPlay(){if(paused)togglePause();}
            @Override public void onPause(){if(!paused)togglePause();}
            @Override public void onStop(){triggerStop();}
            @Override public void onCustomAction(String action,Bundle extras){
                if(MARK.equals(action))addMark();
                else if(STOP.equals(action))triggerStop();
                else if(PAUSE.equals(action))togglePause();
            }
        },ui);
        ms.setActive(true);
        mediaSession=ms;
        updateMediaSession();
    }

    private void updateMediaSession(){
        MediaSession ms=mediaSession;
        if(ms==null)return;
        try{
            ms.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE,"Umarell")
                    .putString(MediaMetadata.METADATA_KEY_ARTIST,recordingSubtitle())
                    .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART,coverArt())
                    .build());
            long actions=PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_STOP
                    |(paused?PlaybackState.ACTION_PLAY:PlaybackState.ACTION_PAUSE);
            PlaybackState.Builder ps=new PlaybackState.Builder()
                    .setActions(actions)
                    .setState(paused?PlaybackState.STATE_PAUSED:PlaybackState.STATE_PLAYING,recorded,paused?0f:1f)
                    .addCustomAction(new PlaybackState.CustomAction.Builder(MARK,tr("Метка","Mark"),R.drawable.ic_notif_mark).build())
                    .addCustomAction(new PlaybackState.CustomAction.Builder(STOP,tr("Стоп","Stop"),R.drawable.ic_notif_stop).build());
            ms.setPlaybackState(ps.build());
        }catch(Exception ignored){}
    }

    private void releaseMediaSession(){
        MediaSession ms=mediaSession;
        mediaSession=null;
        if(ms!=null){
            try{ms.setActive(false);ms.release();}catch(Exception ignored){}
        }
    }

    private void finishAll(String message){
        synchronized(queueLock){
            if(recording||workerThread!=null||!queue.isEmpty()){
                if(!recording&&!queue.isEmpty())ensureWorkerStarted();
                syncPublicState();
                return;
            }
        }
        lastWorkMsg=message;
        status=message;
        workPhase=IDLE;
        phase=IDLE;
        percent=workPercent=0;
        version++;
        releaseMediaSession();
        releaseLock();
        stopForeground(STOP_FOREGROUND_REMOVE);
        if(!uiVisible){
            try{
                Notification done=new Notification.Builder(this,CHANNEL)
                        .setSmallIcon(R.drawable.ic_notification).setContentTitle("Umarell").setContentText(message)
                        .setContentIntent(PendingIntent.getActivity(this,10,
                                new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP),
                                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT))
                        .setAutoCancel(true).build();
                getSystemService(NotificationManager.class).notify(DONE_NOTICE,done);
            }catch(SecurityException ignored){}
        }
        stopSelfResult(latestStart);
    }

    private void progress(int p){
        workPercent=Math.min(100,p);
        workStatus=withQueue((workPhase==IMPORTING?tr("Импорт аудио · ","Importing audio · "):tr("Расшифровка · ","Transcribing · "))+workPercent+"%");
        syncPublicState();
        if(!recording&&SystemClock.elapsedRealtime()-lastNotify>1300)notifyState(false);
    }

    private void requestFocus(){
        try{
            AudioManager am=getSystemService(AudioManager.class);
            if(am==null)return;
            focusReq=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setOnAudioFocusChangeListener(change->{}).build();
            am.requestAudioFocus(focusReq);
        }catch(Exception ignored){}
    }

    private void abandonFocus(){
        try{
            AudioManager am=getSystemService(AudioManager.class);
            if(am!=null&&focusReq!=null)am.abandonAudioFocusRequest(focusReq);
        }catch(Exception ignored){}
        focusReq=null;
    }

    @SuppressLint("MissingPermission")
    private void capture(String id,JSONObject m)throws Exception {
        File f=Store.file(this,id,".wav");
        int channel=AudioFormat.CHANNEL_IN_MONO, pcm=AudioFormat.ENCODING_PCM_16BIT;
        int minBuf=AudioRecord.getMinBufferSize(Wave.RATE,channel,pcm);
        int buffer=Math.max(65536,minBuf>0?2*minBuf:65536);
        AudioRecord audio=new AudioRecord(MediaRecorder.AudioSource.MIC,Wave.RATE,channel,pcm,buffer);
        if(audio.getState()!=AudioRecord.STATE_INITIALIZED){
            audio.release();
            audio=new AudioRecord(MediaRecorder.AudioSource.DEFAULT,Wave.RATE,channel,pcm,buffer);
        }
        Thread captions=null;
        requestFocus();
        try(RandomAccessFile out=new RandomAccessFile(f,"rw")){
            if(audio.getState()!=AudioRecord.STATE_INITIALIZED)throw new IOException("Микрофон недоступен");
            Wave.header(out,0);
            mic=audio;audio.startRecording();
            if(audio.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException("Микрофон занят");
            recordStatus=tr("Идёт запись","Recording");syncPublicState();notifyState(true);
            captions=new Thread(()->{
                try{Transcribe.live(this,f,m,()->!stopping,s->preview=s);}
                catch(Throwable e){preview=tr("Текст будет доступен после остановки записи.","Transcript will appear after recording stops.");}
            },"Umarell-captions");
            captions.start();
            byte[] buf=new byte[3200];
            long length=0,checkpoint=0;
            while(!stopping){
                int n=audio.read(buf,0,buf.length);
                if(n<0){if(stopping)break;throw new IOException("Ошибка микрофона "+n);}
                if(paused)continue;
                n&=~1;
                if(n==0)continue;
                if(length+n>Wave.MAX_DATA)throw new IOException("Достигнут предел WAV");
                out.write(buf,0,n);
                length+=n;recorded=length/32;
                int max=0;
                for(int k=0;k<n;k+=2)max=Math.max(max,Math.abs((buf[k]&255)|(buf[k+1]<<8)));
                waveform.append(max);
                if(SystemClock.elapsedRealtime()-lastNotify>=1000){
                    updateMediaSession();
                    notifyState(true);
                }
                if(length-checkpoint>=160000){
                    Wave.header(out,length);out.getFD().sync();checkpoint=length;
                    if(f.getParentFile().getUsableSpace()<16L*1024*1024)throw new IOException("Недостаточно места");
                }
            }
            Wave.header(out,length);out.getFD().sync();
        }finally{
            stopping=true;mic=null;
            try{audio.stop();}catch(Exception ignored){}
            audio.release();
            abandonFocus();
            if(captions!=null)captions.join();
            if(f.length()>=Wave.HEADER)Wave.repair(f);
        }
    }

    private void foreground(){
        if(Build.VERSION.SDK_INT>=30)startForeground(NOTICE,notification(),recording?
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE:ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NOTICE,notification());
    }

    private void transitionForeground(){
        try{
            if(recording&&mediaSession==null)startMediaSession();
            foreground();
        }catch(RuntimeException e){
            android.util.Log.w("Umarell","Foreground type switch fallback",e);
            try{getSystemService(NotificationManager.class).notify(NOTICE,notification());}catch(SecurityException ignored){}
        }
    }

    private void notifyState(boolean forRecording){
        lastNotify=SystemClock.elapsedRealtime();
        if(forRecording!=recording)return;
        try{getSystemService(NotificationManager.class).notify(NOTICE,notification());}catch(SecurityException ignored){}
    }

    private PendingIntent actionIntent(int code,String action){
        return PendingIntent.getService(this,code,
                new Intent(this,RecordingService.class).setAction(action),
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification.Action iconButton(int code,String action,int iconRes,String text){
        return new Notification.Action.Builder(
                Icon.createWithResource(this,iconRes),text,actionIntent(code,action)).build();
    }

    private Notification notification(){
        String text=recording?recordingSubtitle():(workStatus.isEmpty()?tr("Обработка…","Processing…"):workStatus);
        Notification.Builder b=new Notification.Builder(this,CHANNEL)
                .setSmallIcon(R.drawable.ic_notification).setContentTitle("Umarell").setContentText(text)
                .setColor(0xFFFF3927)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(PendingIntent.getActivity(this,0,
                        new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP),
                        PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT))
                .setOngoing(true).setOnlyAlertOnce(true);
        if(recording){
            b.setLargeIcon(coverArt());
            if(!paused)b.setUsesChronometer(true).setWhen(System.currentTimeMillis()-recorded);
            b.addAction(iconButton(1,PAUSE,paused?R.drawable.ic_notif_play:R.drawable.ic_notif_pause,paused?tr("Дальше","Resume"):tr("Пауза","Pause")));
            b.addAction(iconButton(2,MARK,R.drawable.ic_notif_mark,tr("Метка","Mark")));
            b.addAction(iconButton(3,STOP,R.drawable.ic_notif_stop,tr("Стоп","Stop")));
            Notification.MediaStyle style=new Notification.MediaStyle().setShowActionsInCompactView(0,1,2);
            if(mediaSession!=null)style.setMediaSession(mediaSession.getSessionToken());
            b.setStyle(style);
        }else{
            b.setProgress(100,workPercent,workPercent==0);
        }
        return b.build();
    }

    @Override public void onDestroy(){
        stopping=true;
        cancelCallSync=true;
        recording=false;
        synchronized(queueLock){
            for(Job q:queue)if(q.hideUntilDone)hiddenIds.remove(q.id);
            queue.clear();
            queuedCount=0;
            queueLock.notifyAll();
        }
        AudioRecord r=mic;
        if(r!=null)try{r.stop();}catch(Exception ignored){}
        if(recordThread!=null)recordThread.interrupt();
        if(workerThread!=null)workerThread.interrupt();
        activeWorker=null;
        workPhase=IDLE;
        phase=IDLE;
        recordingId="";
        processingId="";
        hiddenIds.clear();
        releaseMediaSession();
        releaseLock();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i){return null;}
}
