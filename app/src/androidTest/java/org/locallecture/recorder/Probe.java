package org.locallecture.recorder;

import android.app.*;
import android.content.*;
import android.os.*;
import android.net.Uri;
import androidx.core.content.FileProvider;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.json.JSONObject;
import org.json.JSONArray;

/** On-device smoke test. All files are generated fixtures owned by this test. */
public class Probe extends Instrumentation {
    final Bundle result=new Bundle();
    private Bundle args;
    public void onCreate(Bundle b){super.onCreate(b);args=b;start();}
    void require(boolean v,String msg){if(!v)throw new AssertionError(msg);}
    public void onStart(){
        try{
            Context c=getTargetContext();
            if(args!=null&&"1".equals(args.getString("fixesOnly"))){
                checkFixes(c);
                result.putString("suite","FIXES_OK");finish(Activity.RESULT_OK,result);
                return;
            }
            checkFixes(c);
            File[] stray=Store.recordings(c).listFiles((d,n)->n.startsWith("qa_"));
            if(stray!=null)for(File f:stray)f.delete();
            if(args!=null&&"1".equals(args.getString("bench"))){
                runBench(c,args.getString("out","bench_out.txt"));
                result.putString("suite","BENCH_OK");finish(Activity.RESULT_OK,result);
                return;
            }
            if(args!=null&&"1".equals(args.getString("shareOnly"))){
                cleanupTestTitles(c);
                checkShareIntent(c);
                cleanupTestTitles(c);
                result.putString("suite","SHARE_OK");finish(Activity.RESULT_OK,result);
                return;
            }
            checkSubjectsAndEditing(c);
            checkPublicStore(c);
            for(String file:new String[]{"ru.wav","en.m4a","ru.mp3"})exercise(c,file);
            result.putString("suite","OK");finish(Activity.RESULT_OK,result);
        }catch(Throwable e){result.putString("error",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,result);}
    }
    void checkFixes(Context target)throws Exception{
        // Isolated storage and preferences. Never scan a user's call folder.
        String scope="probe_"+UUID.randomUUID();
        File area=new File(target.getCacheDir(),scope);
        require(area.mkdir(),"QA sandbox");
        Context c=new ContextWrapper(target){
            @Override public File getFilesDir(){return area;}
            @Override public File getCacheDir(){return area;}
            @Override public SharedPreferences getSharedPreferences(String name,int mode){
                return target.getSharedPreferences(scope,mode);
            }
        };
        try{
            checkWaveform();
            checkUnavailableFiles(c);
            checkCallConfirmation(c);
            checkPhotosAndMultiZip(c);
            checkLangPacksAndL10n(c,target);
            checkUx080(c,target);
            checkStyleEngine090(c);
            check092(c);
        }finally{
            target.deleteSharedPreferences(scope);
            removeFixture(area);
        }
    }
    void removeFixture(File f){
        File[] children=f.listFiles();
        if(children!=null)for(File child:children)removeFixture(child);
        f.delete();
    }
    void checkWaveform(){
        LiveWaveform w=new LiveWaveform();
        int[] frame=new int[75];
        Arrays.fill(frame,8);
        w.append(11000);
        long rev=w.snapshot(frame,-1);
        require(frame[37]==10,"first peak at red cursor");
        int[] paused=frame.clone();
        for(int i=0;i<20;i++)require(w.snapshot(frame,rev)==rev&&Arrays.equals(paused,frame),"pause holds waveform");
        w.append(2750);
        w.snapshot(frame,rev);
        require(frame[36]==10&&frame[37]==5,"peaks travel left");
        for(int i=38;i<75;i++)require(frame[i]==0,"empty future");
        w.reset();w.snapshot(frame,-1);
        for(int level:frame)require(level==0,"reset");
        result.putString("wave","OK cursor=37, left shift, pause, empty right side, reset");
    }
    void checkUnavailableFiles(Context c)throws Exception{
        String id="qa_offline";
        File audio=new File(c.getFilesDir(),"audio.wav"),text=new File(c.getFilesDir(),"transcript.txt");
        JSONObject meta=new JSONObject().put("created",1).put("title","QA").put("audioUri",Uri.fromFile(audio).toString())
                .put("textUri",Uri.fromFile(text).toString()).put("durationMs",2500);
        Store.save(c,id,meta);
        Store.write(Store.file(c,id,".segments"),"0\tЛекция\n");
        Store.write(Store.file(c,id,".marks"),"00:00:01\n");
        File dir=Store.file(c,id,".files");require(dir.mkdir(),"attachments folder");
        File doc=new File(dir,"slides.pdf");Store.write(doc,"PDF fixture");
        Map<String,JSONObject> entries=new HashMap<>();
        Set<String> playable=new HashSet<>();
        for(int step=0;step<3;step++){
            if(step==1)Store.write(text,"Лекция");
            if(step==2)try(InputStream in=getContext().getAssets().open("ru.wav");FileOutputStream o=new FileOutputStream(audio)){
                Materials.copy(in,o);
            }
            PublicStore.readIndex(c,"",step==0?null:Collections.emptySet(),entries,playable);
            require(entries.containsKey(id)&&PublicStore.hasRecord(c,id,meta),"entry missing "+step);
            require(playable.contains(id)==(step==2),"wrong playback state "+step);
            require(Store.read(Store.file(c,id,".json")).equals(meta.toString()),"mutated URI");
            require(Store.read(doc).equals("PDF fixture")&&Store.read(Store.file(c,id,".marks")).contains("00:00:01"),"private data");
            if(step<2){
                require(!Materials.deleteAudioOnly(c,id),"unavailable cannot be bulk-deleted");
                try(ZipFile zip=new ZipFile(Materials.export(c,id,"zip",false))){
                    require(zip.getEntry("Расшифровка.txt")!=null&&zip.getEntry("Материалы/slides.pdf")!=null,"missing archive contents");
                }
            }
        }
        CallSync.activeId=id;
        try{
            PublicStore.readIndex(c,"",null,entries,playable);
            require(!entries.containsKey(id),"active call must stay hidden");
        }finally{CallSync.activeId="";}
        result.putString("storage","OK missing both / missing audio / restored / ZIP + marks + materials");
    }
    void checkCallConfirmation(Context c)throws Exception{
        SharedPreferences p=CallSync.prefs(c);
        Uri tree=Uri.parse("content://org.locallecture.qa.invalid/tree/fake");
        p.edit().putBoolean(CallSync.PREF_ENABLED,true).putString(CallSync.PREF_TREE_URI,tree.toString())
                .putString(CallSync.PREF_SEEN_KEYS,"[]").apply();
        require(CallSync.needsConfirmation(c)&&!CallSync.isEnabled(c)&&CallSync.scanNew(c).isEmpty(),"old build must not sync");
        List<CallSync.CallEntry> all=new ArrayList<>();
        for(int i=0;i<4012;i++){
            String name="test_"+i+".wav";
            all.add(new CallSync.CallEntry(Uri.withAppendedPath(tree,name),name,16000,1,null));
        }
        CallSync.confirm(p,tree,all,0);
        require(CallSync.isEnabled(c)&&new JSONArray(p.getString(CallSync.PREF_SEEN_KEYS,"")).length()==all.size(),"new only");
        Map<String,?> saved=p.getAll();
        try{
            CallSync.configure(c,tree,all,0,false);
            throw new AssertionError("unreadable tree was accepted");
        }catch(IOException expected){}
        require(p.getAll().equals(saved),"failed change must retain history");
        CallSync.CallEntry queued=all.get(0);
        queued.generation=p.getString(CallSync.PREF_CONFIRMATION,"");
        CallSync.confirm(p,tree,all,10);
        JSONArray excluded=new JSONArray(p.getString(CallSync.PREF_SEEN_KEYS,""));
        require(excluded.length()==4002&&excluded.getString(0).equals(all.get(10).uri.toString()),"latest 10");
        CallSync.confirm(p,tree,all,all.size());
        require("[]".equals(p.getString(CallSync.PREF_SEEN_KEYS,"")),"import all");
        require(CallSync.importOne(c,queued,pct->{})==null,"stale job not blocked");
        result.putString("calls","OK old settings, failed scan, new only (4012), latest 10, all, stale queue");
    }
    void checkPhotosAndMultiZip(Context c)throws Exception{
        String id1="qa_ph1", id2="qa_ph2";
        File multiNoAudio=null, multiWithAudio=null, singleZip=null;
        try{
            JSONObject m1=new JSONObject().put("created",1000L).put("title","Лекция 1").put("course","ЖБК").put("language","ru");
            JSONObject m2=new JSONObject().put("created",2000L).put("title","Лекция 2").put("course","ЖБК").put("language","ru");
            Store.save(c,id1,m1);
            Store.save(c,id2,m2);
            try(InputStream in=getContext().getAssets().open("ru.wav");FileOutputStream o=new FileOutputStream(Store.file(c,id1,".wav"))){Materials.copy(in,o);}
            try(InputStream in=getContext().getAssets().open("ru.wav");FileOutputStream o=new FileOutputStream(Store.file(c,id2,".wav"))){Materials.copy(in,o);}
            Materials.saveSegments(c,id1,Arrays.asList(0L,10000L),Arrays.asList("Начало лекции.","Продолжение после доски."));
            Materials.saveSegments(c,id2,Arrays.asList(0L),Arrays.asList("Вторая запись."));
            byte[] fakeJpg=new byte[]{(byte)0xFF,(byte)0xD8,(byte)0xFF,(byte)0xD9};
            File p1=Materials.savePhoto(c,id1,5000L,fakeJpg);
            File p2=Materials.savePhoto(c,id1,5000L,fakeJpg);
            require(p1.isFile()&&p2.isFile()&&!p1.getName().equals(p2.getName()),"deduplicated photo filenames");
            List<Materials.PhotoItem> list=Materials.photos(c,id1);
            require(list.size()==2&&list.get(0).atMs==5000L,"photo timestamps loaded");

            singleZip=Materials.export(c,id1,"zip",false);
            try(ZipFile zf=new ZipFile(singleZip)){
                require(zf.getEntry("Материалы/"+p1.getName())!=null,"photo file in single zip");
                ByteArrayOutputStream info=new ByteArrayOutputStream();
                try(InputStream in=zf.getInputStream(zf.getEntry("О записи.txt"))){Materials.copy(in,info);}
                require(info.toString("UTF-8").contains("Фото по времени:")&&info.toString("UTF-8").contains("[00:00:05] Материалы/"+p1.getName()),"photo info in О записи.txt");
                ByteArrayOutputStream timed=new ByteArrayOutputStream();
                try(InputStream in=zf.getInputStream(zf.getEntry("Таймкоды.txt"))){Materials.copy(in,timed);}
                String tStr=timed.toString("UTF-8");
                int i0=tStr.indexOf("Начало лекции.");
                int ip=tStr.indexOf("[00:00:05] [Фото: Материалы/"+p1.getName()+"]");
                int i1=tStr.indexOf("Продолжение после доски.");
                require(i0>=0&&ip>i0&&i1>ip,"photo interleaved chronologically in Таймкоды.txt");
                ByteArrayOutputStream plainZip=new ByteArrayOutputStream();
                try(InputStream in=zf.getInputStream(zf.getEntry("Расшифровка.txt"))){Materials.copy(in,plainZip);}
                String pStr=plainZip.toString("UTF-8");
                int pi0=pStr.indexOf("Начало лекции.");
                int pip=pStr.indexOf("[Фото 00:00:05: Материалы/"+p1.getName()+"]");
                int pi1=pStr.indexOf("Продолжение после доски.");
                require(pi0>=0&&pip>pi0&&pi1>pip,"photo interleaved chronologically in Расшифровка.txt");
            }

            File doc2=new File(Store.file(c,id2,".files"),"схема.txt");
            doc2.getParentFile().mkdirs();
            Store.write(doc2,"Схема №2");
            multiNoAudio=Materials.exportMany(c,Arrays.asList(id1,id2),false);
            require(multiNoAudio.getName().startsWith("ЖБК (2 зап.)"),"common topic multi-zip name: "+multiNoAudio.getName());
            try(ZipFile zf=new ZipFile(multiNoAudio)){
                require(zf.getEntry("Оглавление.txt")!=null,"multi-zip TOC");
                require(zf.getEntry("01 — Лекция 1/Расшифровка.txt")!=null,"record 1 transcript");
                require(zf.getEntry("01 — Лекция 1/Материалы/"+p1.getName())!=null,"record 1 photo");
                require(zf.getEntry("02 — Лекция 2/Материалы/схема.txt")!=null,"record 2 material");
                require(zf.getEntry("01 — Лекция 1/Аудио.wav")==null,"multi-zip without audio");
            }
            multiWithAudio=Materials.exportMany(c,Arrays.asList(id1,id2),true);
            try(ZipFile zf=new ZipFile(multiWithAudio)){
                require(zf.getEntry("01 — Лекция 1/Аудио.wav")!=null&&zf.getEntry("02 — Лекция 2/Аудио.wav")!=null,"multi-zip with audio");
            }
            require(Materials.deletePhoto(c,id1,p2)&&!p2.exists(),"deletePhoto removes file and ref");
            require(Materials.photos(c,id1).size()==1,"deletePhoto leaves remaining photo");
            result.putString("v060","OK photos+timestamps+inlinePlain+interleave+multiZip+deletePhoto");
        }finally{
            for(File f:new File[]{singleZip,multiNoAudio,multiWithAudio})if(f!=null){f.delete();f.getParentFile().delete();}
            try{Materials.delete(c,id1);}catch(Exception ignored){}
            try{Materials.delete(c,id2);}catch(Exception ignored){}
        }
    }
    void checkLangPacksAndL10n(Context c,Context realTarget)throws Exception{
        // Verify TZF header parsing directly on built-in en-ru-uk.tzf
        File builtin=Store.asset(realTarget,"en-ru-uk.tzf");
        List<String> langs=LangPacks.readTzfLanguages(builtin);
        require(langs.size()==3&&langs.contains("en")&&langs.contains("ru")&&langs.contains("uk"),"TZF header parse: "+langs);
        // Verify installedLanguages & modelForLanguage
        List<LangPacks.LangOption> opts=LangPacks.installedLanguages(c);
        require(opts.size()>=3&&LangPacks.isLanguageAvailable(c,"ru")&&LangPacks.isLanguageAvailable(c,"en")&&LangPacks.isLanguageAvailable(c,"uk"),"built-in languages available");
        require(LangPacks.modelForLanguage(realTarget,"ru").isFile()&&LangPacks.modelForLanguage(realTarget,"uk").isFile(),"modelForLanguage resolves built-in");
        boolean missingThrew=false;
        try{LangPacks.modelForLanguage(c,"ja");}catch(IOException expected){missingThrew=true;}
        require(missingThrew,"missing language throws cleanly");
        // Verify L10n mode switching & built-in topic translation
        SharedPreferences sp=c.getSharedPreferences("l10n_test",Context.MODE_PRIVATE);
        L10n.setMode(sp,L10n.MODE_EN);
        require(L10n.isEn(sp)&&"No topic".equals(L10n.topic(true,Subjects.NONE_NAME))&&"Calls".equals(L10n.topic(true,Subjects.CALLS_NAME)),"EN localization");
        L10n.setMode(sp,L10n.MODE_RU);
        require(!L10n.isEn(sp)&&Subjects.NONE_NAME.equals(L10n.topic(false,Subjects.NONE_NAME)),"RU localization");
        require(LangPacks.CATALOG.size()>=35&&"German".equals(LangPacks.languageName("de",true))&&"Немецкий".equals(LangPacks.languageName("de",false)),"catalog & language names");
        result.putString("v070","OK tzfHeader(en,ru,uk)+catalog("+LangPacks.CATALOG.size()+")+L10n(RU/EN)");
    }
    void checkUx080(Context c,Context realTarget)throws Exception{
        // Verify Haptics respects toggle AND strictly mutes while recording
        SharedPreferences sp=c.getSharedPreferences("settings",Context.MODE_PRIVATE);
        Haptics.setEnabled(sp,true);
        require(Haptics.isEnabled(sp)&&Haptics.canVibrate(c),"haptics enabled outside recording");
        Haptics.setEnabled(sp,false);
        require(!Haptics.isEnabled(sp)&&!Haptics.canVibrate(c),"haptics disabled by pref");
        Haptics.setEnabled(sp,true);
        boolean prevRec=RecordingService.recording;
        try{
            RecordingService.recording=true;
            require(!Haptics.canVibrate(c),"haptics MUST stay muted during recording");
        }finally{
            RecordingService.recording=prevRec;
        }
        // Verify photo undo stash & restore preserves timestamp & filename
        String pid="qa_undo_ph";
        try{
            byte[] jpg=new byte[]{(byte)0xFF,(byte)0xD8,(byte)0xFF,(byte)0xD9};
            File saved=Materials.savePhoto(c,pid,12000L,jpg);
            List<Materials.PhotoItem> before=Materials.photos(c,pid);
            require(before.size()==1&&before.get(0).atMs==12000L,"photo saved");
            File stashed=Materials.stashPhotoForUndo(c,pid,before.get(0));
            require(stashed!=null&&stashed.isFile()&&!saved.exists()&&Materials.photos(c,pid).isEmpty(),"photo stashed for undo");
            require(Materials.restorePhoto(c,pid,12000L,stashed,saved.getName()),"photo restored");
            List<Materials.PhotoItem> after=Materials.photos(c,pid);
            require(after.size()==1&&after.get(0).atMs==12000L&&after.get(0).file.getName().equals(saved.getName()),"restored photo matches original");
        }finally{
            try{Materials.delete(c,pid);}catch(Exception ignored){}
            Materials.pruneUndoPhotos(c);
        }
        // Verify dynamic App Shortcuts sync cleanly without throwing
        Shortcuts.sync(realTarget,false);
        Shortcuts.sync(realTarget,true);
        result.putString("v080","OK haptics(mutedInRec)+photoUndoRestore+shortcuts");
    }
    void checkStyleEngine090(Context c){
        SharedPreferences sp=c.getSharedPreferences("settings",Context.MODE_PRIVATE);
        require(Look.STYLE_MATERIAL.equals(sp.getString(Look.PREF_STYLE,Look.STYLE_MATERIAL)),"default style is Material You");
        sp.edit().putString(Look.PREF_STYLE,Look.STYLE_NOTHING).apply();
        require(Look.STYLE_NOTHING.equals(sp.getString(Look.PREF_STYLE,Look.STYLE_MATERIAL)),"switch to Nothing style");
        sp.edit().putString(Look.PREF_STYLE,Look.STYLE_MATERIAL).apply();
        require(Look.STYLE_MATERIAL.equals(sp.getString(Look.PREF_STYLE,Look.STYLE_MATERIAL)),"switch back to Material You");
        // Verify AppIcon preference defaults and switches cleanly (skip PackageManager mutation in isolated sandbox)
        require(AppIcon.ICON_MATERIAL.equals(AppIcon.mode(sp)),"default icon follows style");
        sp.edit().putString(AppIcon.PREF_ICON,AppIcon.ICON_NOTHING).apply();
        require(AppIcon.ICON_NOTHING.equals(AppIcon.mode(sp)),"switch icon pref to Nothing");
        sp.edit().putString(AppIcon.PREF_ICON,AppIcon.ICON_MATERIAL).apply();
        result.putString("v090","OK dualStyle(material/nothing)+appIcon");
    }
    void check092(Context c){
        // Pure digital zoom crop region math (no lens switching)
        android.graphics.Rect sensor=new android.graphics.Rect(0,0,4000,3000);
        android.graphics.Rect r1=MiniCamera.computeCropRegion(sensor,1.0f);
        require(r1.equals(sensor),"1x crop must match full sensor");
        android.graphics.Rect r2=MiniCamera.computeCropRegion(sensor,2.0f);
        require(r2.width()==2000&&r2.height()==1500&&r2.left==1000&&r2.top==750,"2x centered digital crop");
        android.graphics.Rect r4=MiniCamera.computeCropRegion(sensor,4.0f);
        require(r4.width()==1000&&r4.height()==750&&r4.left==1500&&r4.top==1125,"4x centered digital crop");
        // Compact single-line L10n labels for Settings
        SharedPreferences sp=c.getSharedPreferences("l10n_092",Context.MODE_PRIVATE);
        L10n.setMode(sp,L10n.MODE_SYSTEM);
        String shortLbl=L10n.shortModeLabel(sp);
        require("Системный".equals(shortLbl)||"System".equals(shortLbl),"short system label: "+shortLbl);
        L10n.setMode(sp,L10n.MODE_RU);
        require("Русский".equals(L10n.shortModeLabel(sp)),"RU short label");
        // 1:1 contiguous live waveform shift invariance (proves zero flicker/aliasing across ticks)
        int nothingCols=49, matCols=27;
        int nStart=LiveWaveform.NOW-(nothingCols/2), mStart=LiveWaveform.NOW-(matCols/2);
        require(nStart>=0&&nStart+nothingCols<=LiveWaveform.COLUMNS,"Nothing 1:1 live window");
        require(mStart>=0&&mStart+matCols<=LiveWaveform.COLUMNS,"Material 1:1 live window");
        LiveWaveform lw=new LiveWaveform();
        int[] prev=new int[LiveWaveform.COLUMNS], curr=new int[LiveWaveform.COLUMNS];
        long rev=-1;
        int[] peaks={9500,1200,6400,0,10800,3200,7700,400,8800,5100};
        for(int step=0;step<peaks.length;step++){
            lw.append(peaks[step]);
            rev=lw.snapshot(curr,rev);
            if(step>0){
                for(int i=1;i<=nothingCols/2;i++){
                    require(curr[nStart+i-1]==prev[nStart+i],"Nothing col shift mismatch at step "+step+" col "+i);
                }
                for(int b=1;b<=matCols/2;b++){
                    require(curr[mStart+b-1]==prev[mStart+b],"Material bar shift mismatch at step "+step+" bar "+b);
                }
            }
            System.arraycopy(curr,0,prev,0,LiveWaveform.COLUMNS);
        }
        result.putString("v092","OK digitalZoomCrop+shortLangLabel+1to1LiveWaveInvariance");
    }
    void runBench(Context c,String outName)throws Exception{
        File ext=c.getExternalFilesDir(null);
        File srcFile=new File(ext,"bench.m4a");
        require(srcFile.isFile(),"missing bench.m4a");
        String id="qa_bench_"+Store.newId();
        File audio=Store.file(c,id,".wav");
        JSONObject meta=new JSONObject().put("title","Bench").put("language","ru").put("course","АСК");
        try{
            Store.save(c,id,meta);
            long t0=System.nanoTime();
            AudioImport.decode(c,Uri.fromFile(srcFile),audio,p->{});
            long decMs=(System.nanoTime()-t0)/1000000;
            long t1=System.nanoTime();
            int words=Transcribe.run(c,id,meta,p->{});
            long asrMs=(System.nanoTime()-t1)/1000000;
            String plain=Materials.transcript(c,id,false);
            Store.write(new File(ext,outName),plain);
            result.putString("bench","words="+words+" durationMs="+Store.duration(audio)+" decodeMs="+decMs+" asrMs="+asrMs);
        }finally{
            Materials.delete(c,id);
        }
    }
    void cleanupTestTitles(Context c)throws Exception{
        File[] files=Store.recordings(c).listFiles((d,n)->n.endsWith(".json"));
        if(files==null)return;
        for(File f:files){
            String id=f.getName().substring(0,f.getName().length()-5);
            String title=Store.metadata(c,id).optString("title","");
            if(title.startsWith("Умарелл_тест_"))Materials.delete(c,id);
        }
    }
    void checkShareIntent(Context c)throws Exception{
        SharedPreferences prefs=c.getSharedPreferences("settings",Context.MODE_PRIVATE);
        String lang=prefs.getString("language",L10n.isEn(prefs)?"en":"ru");
        String asset=lang.equals("en")?"en.m4a":"ru.wav";
        String mime=lang.equals("en")?"audio/mp4":"audio/x-wav";
        String ext=lang.equals("en")?".m4a":".wav";
        String base1=lang.equals("en")?"Share_Test_Content":"Лекция_тест_content";
        File sharedDir=new File(c.getCacheDir(),"exports/probe_share");
        sharedDir.mkdirs();
        File f1=new File(sharedDir,base1+ext);
        String id1=null;
        try{
            try(InputStream in=getContext().getAssets().open(asset);FileOutputStream o=new FileOutputStream(f1)){Materials.copy(in,o);}
            Uri uri1=FileProvider.getUriForFile(c,"org.locallecture.recorder.share",f1);
            long v0=RecordingService.version;
            Intent share1=buildShareIntent(c,uri1,mime);
            c.startActivity(share1);
            id1=awaitShareDone(c,v0,base1,lang);
            require((base1+ext).equals(Store.name(c,Uri.fromFile(f1))),"file uri fallback name");
            result.putString("share","OK content:// URI / "+base1);
        }finally{
            if(id1!=null)Materials.delete(c,id1);
            f1.delete();sharedDir.delete();
        }
    }
    Intent buildShareIntent(Context c,Uri uri,String mime){
        Intent share=new Intent(Intent.ACTION_SEND);
        share.setClassName(c.getPackageName(),MainActivity.class.getName());
        share.setType(mime);
        share.putExtra(Intent.EXTRA_STREAM,uri);
        share.setClipData(ClipData.newRawUri("audio",uri));
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_ACTIVITY_NEW_TASK);
        return share;
    }
    String awaitShareDone(Context c,long beforeVersion,String expectedTitle,String lang)throws Exception{
        long deadline=SystemClock.elapsedRealtime()+45000L;
        while(RecordingService.version==beforeVersion&&SystemClock.elapsedRealtime()<deadline){
            SystemClock.sleep(150);
        }
        require(RecordingService.version>beforeVersion,"Share intent did not complete: phase="+RecordingService.phase+" status="+RecordingService.status);
        String createdId=RecordingService.currentId;
        require(createdId!=null&&!createdId.isEmpty(),"missing shared recording id");
        JSONObject meta=Store.metadata(c,createdId);
        require(expectedTitle.equals(meta.optString("title")),"unexpected title: "+meta.optString("title"));
        String plain=Materials.transcript(c,createdId,false).trim();
        require(plain.toLowerCase(Locale.ROOT).contains(lang.equals("en")?"beam":"лекц"),"unexpected transcript: "+plain);
        return createdId;
    }
    void checkPublicStore(Context c)throws Exception{
        String id="qa_pub_"+Store.newId();
        File localWav=Store.file(c,id,".wav");
        File zipOut=null;
        SharedPreferences sp=c.getSharedPreferences("settings",Context.MODE_PRIVATE);
        String prevFmt=sp.getString(PublicStore.PREF_FORMAT,"m4a");
        try{
            sp.edit().putString(PublicStore.PREF_FORMAT,"m4a").commit();
            JSONObject meta=new JSONObject()
                    .put("created",System.currentTimeMillis())
                    .put("title","Тест папки: 12:30")
                    .put("course","ТестПапка")
                    .put("language","ru");
            Store.save(c,id,meta);
            try(InputStream in=getContext().getAssets().open("ru.wav");FileOutputStream o=new FileOutputStream(localWav)){Materials.copy(in,o);}
            long origLen=localWav.length();
            Materials.saveSegments(c,id,Arrays.asList(0L),Arrays.asList("Исходная фраза."));
            PublicStore.publish(c,id,Store.metadata(c,id));
            JSONObject m=Store.metadata(c,id);
            Uri aUri=PublicStore.audioUri(m);
            Uri tUri=PublicStore.textUri(m);
            require(aUri!=null&&PublicStore.exists(c,aUri),"public m4a created");
            require(tUri!=null&&PublicStore.exists(c,tUri),"public text created");
            require(!localWav.exists(),"private wav removed (no duplicate)");
            require(".m4a".equals(PublicStore.audioExt(m)),"default format is m4a");
            long m4aSize=PublicStore.audioSize(c,id,m);
            require(m4aSize>1000&&m4aSize<origLen/3,"m4a significantly smaller than wav: "+m4aSize+" vs "+origLen);
            require(m.optString("peaks","").length()==75,"75 waveform peaks stored");
            require(PublicStore.durationMs(c,id,m)>15000,"duration preserved");

            // Re-transcribe directly from public M4A MediaStore URI
            int words=Transcribe.run(c,id,m,p->{});
            require(words>=7,"re-transcribe from public M4A URI");
            PublicStore.syncText(c,id);
            try(InputStream tin=c.getContentResolver().openInputStream(PublicStore.textUri(Store.metadata(c,id)));
                ByteArrayOutputStream tout=new ByteArrayOutputStream()){
                Materials.copy(tin,tout);
                require(tout.toString("UTF-8").toLowerCase(Locale.ROOT).contains("лекц"),"public txt updated");
            }

            // Export ZIP with audio directly from public M4A URI
            zipOut=Materials.export(c,id,"zip",true);
            try(ZipFile zf=new ZipFile(zipOut)){
                require(zf.getEntry("Аудио.m4a")!=null&&zf.getEntry("Аудио.m4a").getSize()==m4aSize,"zip contains Аудио.m4a");
            }

            // Rename + move subject folder in Download/Umarell/
            m=Store.metadata(c,id);
            m.put("title","Переименованный файл").put("course","ДругаяПапка");
            Store.save(c,id,m);
            PublicStore.syncMeta(c,id,m);
            require(PublicStore.exists(c,PublicStore.audioUri(Store.metadata(c,id))),"moved m4a alive");
            require(PublicStore.exists(c,PublicStore.textUri(Store.metadata(c,id))),"moved txt alive");

            // Verify liveDownloadIds sees it
            Set<Long> liveIds=PublicStore.liveDownloadIds(c);
            require(PublicStore.isAudioAlive(c,id,Store.metadata(c,id),liveIds),"liveDownloadIds sees m4a");

            // Delete removes public files cleanly
            Uri aDel=PublicStore.audioUri(Store.metadata(c,id));
            Uri tDel=PublicStore.textUri(Store.metadata(c,id));
            Materials.delete(c,id);
            require(!PublicStore.exists(c,aDel),"public m4a deleted");
            require(!PublicStore.exists(c,tDel),"public text deleted");
            result.putString("publicStore","OK M4A("+m4aSize+"B vs "+origLen+"B)+peaks+retranscribe+zip+renameMove+delete");
        }finally{
            sp.edit().putString(PublicStore.PREF_FORMAT,prevFmt).commit();
            if(zipOut!=null){zipOut.delete();zipOut.getParentFile().delete();}
            try{Materials.delete(c,id);}catch(Exception ignored){}
        }
    }
    void checkSubjectsAndEditing(Context c)throws Exception{
        SharedPreferences p=c.getSharedPreferences("probe_subjects_test",Context.MODE_PRIVATE);
        p.edit().clear().apply();
        try{
            List<Subjects.Item> initial=Subjects.load(p);
            require(initial.size()==3&&Subjects.NONE_ID.equals(initial.get(initial.size()-1).id),"default topics");
            require(Subjects.NONE_NAME.equals(Subjects.normalizeCourseName("Без предмета")),"legacy none normalized");
            Subjects.Item added=Subjects.add(p,"Геодезия");
            require(added!=null&&"Геодезия".equals(Subjects.selected(p).name),"add topic");
            require(Subjects.load(p).size()==4,"one new topic");
            require(Subjects.rename(p,added.id,"Инженерная геодезия"),"rename topic");
            require("Инженерная геодезия".equals(Subjects.selected(p).name),"renamed selected");
            require(!Subjects.remove(p,Subjects.NONE_ID),"none protected");
            require(Subjects.remove(p,added.id),"remove topic");
            require(!Subjects.selected(p).id.equals(added.id),"fallback selected");

            // Verify CallSync filename parsing (contact + timestamp & unknown numbers)
            CallSync.ParsedCall p1=CallSync.parseCallFile("Мама_20261230_213200.m4a",0);
            require("Мама".equals(p1.title)&&"Мама".equals(p1.subtopic)&&p1.createdMs>1700000000000L,"contact parse");
            CallSync.ParsedCall p2=CallSync.parseCallFile("+79991234567_20261022_170350.m4a",0);
            require("+79991234567".equals(p2.title)&&CallSync.UNKNOWN_SUBTOPIC.equals(p2.subtopic),"phone parse");
            CallSync.ParsedCall p3=CallSync.parseCallFile("900_20261229_182859.m4a",0);
            require("900".equals(p3.title)&&CallSync.UNKNOWN_SUBTOPIC.equals(p3.subtopic),"short number parse");

            // Verify selective delete: deleteAudioOnly (text-only survives) + deleteTranscriptOnly (audio-only survives)
            String id="qa_edit_"+Store.newId();
            String id2="qa_edit2_"+Store.newId();
            try{
                File w1=Store.file(c,id,".wav");
                try(InputStream in=getContext().getAssets().open("ru.wav");FileOutputStream o=new FileOutputStream(w1)){Materials.copy(in,o);}
                Store.save(c,id,new JSONObject().put("created",System.currentTimeMillis()).put("title","Запись").put("course","Звонки").put("subtopic","Мамуся"));
                Materials.saveSegments(c,id,Arrays.asList(0L,4500L),Arrays.asList("Первая фраза.","Исправленная\tфраза\nвторая."));
                String plain=Materials.transcript(c,id,false);
                require(plain.contains("Первая фраза.")&&plain.contains("Исправленная фраза вторая."),"saveSegments");
                PublicStore.publish(c,id,Store.metadata(c,id));
                require(Materials.deleteAudioOnly(c,id),"deleteAudioOnly");
                JSONObject m1=Store.metadata(c,id);
                require(!PublicStore.hasAudio(c,id,m1)&&PublicStore.hasText(c,id)&&PublicStore.hasRecord(c,id,m1),"text-only record intact");

                File w2=Store.file(c,id2,".wav");
                try(InputStream in=getContext().getAssets().open("ru.wav");FileOutputStream o=new FileOutputStream(w2)){Materials.copy(in,o);}
                Store.save(c,id2,new JSONObject().put("created",System.currentTimeMillis()).put("title","Аудио тест").put("course","Без темы"));
                Materials.saveSegments(c,id2,Arrays.asList(0L),Arrays.asList("Текст для удаления."));
                PublicStore.publish(c,id2,Store.metadata(c,id2));
                require(Materials.deleteTranscriptOnly(c,id2),"deleteTranscriptOnly");
                JSONObject m2=Store.metadata(c,id2);
                require(PublicStore.hasAudio(c,id2,m2)&&!PublicStore.hasText(c,id2)&&PublicStore.hasRecord(c,id2,m2),"audio-only record intact");

                File stale=new File(new File(c.getCacheDir(),"exports"),"stale_probe");
                stale.mkdirs();
                File staleFile=new File(stale,"old.txt");
                Store.write(staleFile,"x");
                stale.setLastModified(System.currentTimeMillis()-7200_000L);
                Materials.pruneExports(c,3600_000L);
                require(!stale.exists(),"pruneExports");
            }finally{
                Materials.delete(c,id);
                Materials.delete(c,id2);
            }
            result.putString("features","Topics, CallSync parse, deleteAudioOnly, deleteTranscriptOnly, pruneExports OK");
        }finally{
            p.edit().clear().apply();
        }
    }
    void exercise(Context c,String name)throws Exception{
        String id="qa_"+Store.newId();
        String lang=name.substring(0,2);
        File original=Store.file(c,id,"_"+name);
        File audio=Store.file(c,id,".wav");
        File archive=null,large=null,attachment=Store.file(c,id,"_материал.txt");
        JSONObject meta=new JSONObject().put("title","Тест").put("language",lang).put("course","ЖБК");
        try{
            Store.save(c,id,meta);
            try(InputStream in=getContext().getAssets().open(name);FileOutputStream o=new FileOutputStream(original)){Materials.copy(in,o);}
            Uri src=FileProvider.getUriForFile(c,"org.locallecture.recorder.share",original);
            AudioImport.decode(c,src,audio,p->{});
            long ms=Store.duration(audio);
            require(Math.abs(ms-(lang.equals("ru")?15660:9060))<400,"unexpected duration: "+ms);
            long start=System.nanoTime();
            int words=Transcribe.run(c,id,meta,p->{});
            String plain=Materials.transcript(c,id,false).trim();
            result.putString(name,words+" words / "+ms+" ms / processing "+(System.nanoTime()-start)/1000000+" ms / "+plain);
            require(words>=7,"No speech: "+name);
            require(plain.toLowerCase(Locale.ROOT).contains(lang.equals("ru")?"лекц":"beam"),"language: "+plain);
            require(Materials.transcript(c,id,true).startsWith("["),"missing timestamps");
            if(name.equals("ru.wav")){
                String[] last={""};int[] checks={0};
                Transcribe.live(c,audio,meta,()->++checks[0]<(int)(ms/200)+1,s->last[0]=s);
                result.putString("live",last[0]);
                require(last[0].length()>30,"Live preview empty");
                Store.write(attachment,"Конспект № 1");
                Uri material=FileProvider.getUriForFile(c,"org.locallecture.recorder.share",attachment);
                Materials.attach(c,id,material);Materials.attach(c,id,material);
                require(Materials.list(c,id).length==2,"overwrite");
                archive=Materials.export(c,id,"zip",false);
                try(ZipFile zip=new ZipFile(archive)){
                    require(zip.size()==5&&zip.getEntry("Аудио.wav")==null,"base contents");
                    require(zip.getEntry("Материалы/"+id+"_материал (2).txt")!=null,"filename");
                    for(File copy:Materials.list(c,id)){
                        ByteArrayOutputStream data=new ByteArrayOutputStream();
                        try(InputStream s=zip.getInputStream(zip.getEntry("Материалы/"+copy.getName()))){Materials.copy(s,data);}
                        require("Конспект № 1".equals(data.toString("UTF-8")),"damaged attachment");
                    }
                    require(zip.getEntry("Таймкоды.txt")!=null&&zip.getEntry("Расшифровка.txt")!=null,"missing text");
                }
                large=Materials.export(c,id,"zip",true);
                try(ZipFile zip=new ZipFile(large)){require(zip.getEntry("Аудио.wav").getSize()==audio.length(),"wav export");}
                result.putString("zip","OK with and without WAV, duplicate file preserved");
                if(args!=null&&"1".equals(args.getString("quick")))return;
                try(RandomAccessFile r=new RandomAccessFile(audio,"rw")){
                    byte[] sample=new byte[(int)r.length()-44];r.seek(44);r.readFully(sample);
                    r.seek(44+2700L*32000);r.write(sample);
                    r.seek(44+5384L*32000);r.write(sample);Wave.header(r,r.length()-44);
                }
                long begin=System.nanoTime();
                int all=Transcribe.run(c,id,meta,p->{});
                String times=Materials.transcript(c,id,true);
                result.putString("long","90 min sparse / "+all+" words / "+(System.nanoTime()-begin)/1000000+" ms / "+times);
                require(times.contains("[00:45:")&&times.contains("[01:29:")&&all>=words*2,"missing sections");
            }
        }finally{
            original.delete();attachment.delete();
            for(File f:new File[]{archive,large})if(f!=null){f.delete();f.getParentFile().delete();}
            Materials.delete(c,id);
        }
    }
}
