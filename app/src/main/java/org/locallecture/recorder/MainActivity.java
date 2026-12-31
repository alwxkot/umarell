package org.locallecture.recorder;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.text.*;
import android.view.*;
import android.widget.*;
import android.webkit.MimeTypeMap;
import androidx.core.content.FileProvider;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;
import static android.view.Gravity.*;
import static org.locallecture.recorder.RecordingService.*;

public final class MainActivity extends Look {
    static final int PICK_AUDIO=30, PICK_FILES=31, SAVE=32, MIC=34, NOTIFY=35, PICK_PHOTOS=36, PICK_CALL_DIR=37, CAM_PERM=38, PICK_LANG_PACK=39;
    static final String PREF_VOL_KEYS="volume_keys_enabled";
    private static final int PAGE_SIZE=60;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private static final ExecutorService io=Executors.newSingleThreadExecutor();
    private static final ExecutorService dlExec=Executors.newSingleThreadExecutor();
    private volatile String downloadingPackId="";
    private volatile int downloadPct;
    private volatile boolean cancelDownload;
    private String langPackQuery="", langPacksReturnPage="settings";
    private LinearLayout langPackList;
    private WavyProgressView activeDlBar;
    private TextView activeDlLabel;
    private final ArrayList<String> ids=new ArrayList<>();
    private final HashMap<String,JSONObject> entries=new HashMap<>();
    private final Set<String> playableIds=new HashSet<>();
    private final Set<String> pendingDeletes=new HashSet<>();
    private final LinkedHashSet<String> selectedIds=new LinkedHashSet<>();
    private final ArrayList<String> visibleIds=new ArrayList<>();
    private String page="home",recordId="",query="",filter="",subFilter="",attachmentId="",searchIndex="";
    private boolean fromArchive,loading,started,working,editMode,pendingSeekPlay,selectMode,callSyncSuppressed;
    private boolean internalActivityLaunch,hasPausedOnce;
    private int shown=-1;
    private long seen,pendingSeekMs=-1;
    private String language;
    private TextView timer,state,wordsView,note,workText,position,photoBtnLabel,queueNote;
    private DotClockView dotTimer;
    private CassetteReelsView cassetteReels;
    private Signal meter;
    private LinearLayout results,playControl,editToggleBox;
    private ProgressBar progressBar;
    private LinearLayout jobBanner;
    private TextView jobLabel;
    private WavyProgressView jobProgress;
    private ImageView recPhotoBtnThumb;
    private View recPhotoBtnThumbWrap,recDotCore,recDotHalo;
    private ViewGroup recPauseBtn;
    private int lastNothingCardPx;
    private PopupWindow langPopup;
    private MiniCamera miniCamera;
    private FrameLayout cameraOverlay;
    private LinearLayout cameraPanel,cameraPhotoPill,cameraMenuStack,cameraOptBtn,recPhotoStrip;
    private HorizontalScrollView recPhotoScroll;
    private ImageView cameraThumbView;
    private View cameraBackdrop,cameraFlashView,cameraShutterBtn;
    private TextView cameraStatusPill,cameraBadge,cameraZoomPill;
    private boolean cameraPinching;
    private TextView seekBadgeLeft,seekBadgeRight;
    private int seekAccSide,seekAccSec;
    private Runnable seekBadgeHide;
    private boolean cameraOpen,cameraClosing,cameraMenuOpen;
    private final ArrayList<Materials.PhotoItem> detailPhotos=new ArrayList<>();
    private MediaPlayer player;
    private boolean prepared;
    private boolean scrubbing,resumeAfterDrag,waitingForSeek;
    private int displayedSecond=-1;
    private int playDuration,generation,currentLine=-1;
    private float speed=1f;
    private final ArrayList<Long> offsets=new ArrayList<>();
    private final ArrayList<TextView[]> cues=new ArrayList<>();
    private final ArrayList<View> cueRows=new ArrayList<>();
    private File saveFile;
    private Uri pendingImport;
    private String pendingName;
    private final Runnable tick=new Runnable(){
        public void run(){if(started){refresh();ui.postDelayed(this,isRecording()&&!paused?33:125);}}
    };
    public void onCreate(Bundle b){
        super.onCreate(b);
        prefs=getSharedPreferences("settings",MODE_PRIVATE);
        isEn=L10n.isEn(prefs);
        language=prefs.getString("language",isEn?"en":"ru");
        if(!LangPacks.isLanguageAvailable(this,language)){
            language=isEn?"en":"ru";
            prefs.edit().putString("language",language).apply();
        }
        if(b==null&&!isRecording())Subjects.select(prefs,Subjects.NONE_ID);
        Shortcuts.sync(this,isEn);
        io.execute(()->{
            Materials.pruneExports(this,24L*3600_000L);
            Materials.pruneUndoPhotos(this);
            int migrated=PublicStore.migratePrivate(this,isRecording()?recordingId:"");
            if(migrated>0)ui.post(()->{
                if(isDestroyed()||isRecording()||dialog!=null)return;
                if(page.equals("home"))home();
                else if(page.equals("archive"))archive();
            });
        });
        if(CallSync.isEnabled(this))CallSyncJobService.schedule(this);
        seen=version;
        if(b!=null){
            recordId=b.getString("id","");attachmentId=b.getString("target","");
            fromArchive=b.getBoolean("archive",false);
            if(b.getString("save")!=null)saveFile=new File(b.getString("save"));
            page=b.getString("page","home");
        }
        if(isRecording())running();
        else if(page.equals("detail")&&exists(recordId))detail(recordId,false);
        else if(page.equals("archive"))archive();
        else if(page.equals("settings"))settingsScreen();
        else if(page.equals("langpacks"))langPacksScreen();
        else home();
        boolean incoming=false;
        if(b==null)incoming=handleIncomingIntent(getIntent());
        if(b==null&&!incoming&&!isBusy()&&page.equals("home")&&dialog==null
                &&!prefs.getBoolean("battery_hint_seen",false)&&!batteryUnrestricted()){
            prefs.edit().putBoolean("battery_hint_seen",true).apply();
            ui.postDelayed(()->{
                if(!isDestroyed()&&!isBusy()&&page.equals("home")&&dialog==null)firstRunBatterySheet();
            },350);
        }
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }
    private Uri extractSharedUri(Intent intent){
        if(intent==null||!Intent.ACTION_SEND.equals(intent.getAction()))return null;
        if((intent.getFlags()&Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)!=0)return null;
        Uri uri;
        if(Build.VERSION.SDK_INT>=33){
            uri=intent.getParcelableExtra(Intent.EXTRA_STREAM,Uri.class);
        }else{
            @SuppressWarnings("deprecation")
            Uri legacy=intent.getParcelableExtra(Intent.EXTRA_STREAM);
            uri=legacy;
        }
        if(uri==null){
            ClipData clip=intent.getClipData();
            if(clip!=null&&clip.getItemCount()>0)uri=clip.getItemAt(0).getUri();
        }
        if(uri==null)uri=intent.getData();
        return uri;
    }
    private String importTitle(Uri uri,Intent intent){
        String raw=Store.name(this,uri);
        if("Файл".equals(raw)&&intent!=null){
            String alt=intent.getStringExtra(Intent.EXTRA_TITLE);
            if(alt==null||alt.trim().isEmpty())alt=intent.getStringExtra(Intent.EXTRA_SUBJECT);
            if(alt!=null&&!alt.trim().isEmpty())raw=Store.clean(alt);
        }
        String title=raw.replaceFirst("\\.[^.]+$","").trim();
        return title.isEmpty()?raw:title;
    }
    private boolean handleIncomingIntent(Intent intent){
        if(intent==null)return false;
        if((intent.getFlags()&Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)!=0)return false;
        String act=intent.getAction();
        if(Shortcuts.ACTION_RECORD.equals(act)){
            setIntent(new Intent(Intent.ACTION_MAIN));
            if(!isRecording()){
                Subjects.select(prefs,Subjects.NONE_ID);
                home();
                ui.post(this::begin);
            }
            return true;
        }
        if(Shortcuts.ACTION_LATEST.equals(act)){
            setIntent(new Intent(Intent.ACTION_MAIN));
            if(!isRecording()){
                index();
                if(!ids.isEmpty())detail(ids.get(0),false,ANIM_NONE);
                else{home();toast(tr("Записей пока нет","No recordings yet"));}
            }
            return true;
        }
        if(Shortcuts.ACTION_ARCHIVE.equals(act)){
            setIntent(new Intent(Intent.ACTION_MAIN));
            if(!isRecording()){
                query=filter=subFilter="";selectMode=false;selectedIds.clear();
                archive(ANIM_NONE);
            }
            return true;
        }
        if(!Intent.ACTION_SEND.equals(act))return false;
        Uri uri=extractSharedUri(intent);
        setIntent(new Intent(Intent.ACTION_MAIN));
        if(uri==null){toast(tr("Не удалось получить аудиофайл","Failed to read audio file"));return false;}
        if(working){
            toast(tr("Дождись завершения текущей операции","Wait for the current operation to finish"));
            return false;
        }
        boolean queued=isBusy();
        start(IMPORT,importTitle(uri,intent),uri);
        if(queued)toast(tr("Файл добавлен в очередь расшифровки","File added to transcription queue"));
        return true;
    }
    protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putString("page",page);b.putString("id",recordId);
        b.putString("target",attachmentId);b.putBoolean("archive",fromArchive);
        if(saveFile!=null)b.putString("save",saveFile.getPath());
    }
    protected void onStart(){
        super.onStart();started=true;uiVisible=true;clearDoneNotice(this);ui.post(tick);
        boolean fromInternal=internalActivityLaunch;
        internalActivityLaunch=false;
        boolean topicReset=false;
        if(hasPausedOnce&&!fromInternal&&!isRecording()&&dialog==null){
            if(!Subjects.NONE_ID.equals(currentSubject().id)){
                Subjects.select(prefs,Subjects.NONE_ID);
                topicReset=true;
            }
        }
        if(!isRecording()&&!working){
            if(page.equals("detail")){
                if(!exists(recordId))backDetail();
                else if(dialog==null&&(playControl!=null)!=PublicStore.hasAudio(this,recordId,Store.metadata(this,recordId)))
                    detail(recordId,false);
            }
            else if(page.equals("settings")&&dialog==null){
                settingsScreen();
            }
            else if((page.equals("home")||page.equals("archive"))&&dialog==null){
                ArrayList<String> prev=new ArrayList<>(ids);
                Set<String> playableBefore=new HashSet<>(playableIds);
                index();
                if(topicReset&&page.equals("home")){
                    home();
                }else if(!prev.equals(ids)||!playableBefore.equals(playableIds)){
                    if(page.equals("archive"))archive();else home();
                }
            }
            if(!isBusy()&&CallSync.isEnabled(this)&&!callSyncSuppressed){
                io.execute(()->{
                    List<CallSync.CallEntry> pending=CallSync.scanNew(this);
                    if(!pending.isEmpty())ui.post(()->{
                        if(!isDestroyed()&&started&&!isBusy()&&!working&&!callSyncSuppressed){
                            startCallSync(0);
                        }
                    });
                });
            }
        }
    }
    protected void onStop(){
        hasPausedOnce=true;
        started=false;uiVisible=false;ui.removeCallbacks(tick);
        commitPendingActionBar();
        dismissLangPopup();
        cleanupEasterEgg();
        if(cameraOpen)closeCameraOverlay(false);
        if(meter!=null)meter.cancelDrag();
        if(player!=null&&prepared&&player.isPlaying())player.pause();
        if(player!=null&&prepared)playIcon();
        super.onStop();
    }
    protected void onDestroy(){commitPendingActionBar();dismissLangPopup();cleanupEasterEgg();closeCameraOverlay(false);release();closeSheet();ui.removeCallbacksAndMessages(null);super.onDestroy();}
    @Override public boolean dispatchKeyEvent(KeyEvent event){
        if(prefs!=null&&prefs.getBoolean(PREF_VOL_KEYS,true)&&isRecording()&&dialog==null){
            int code=event.getKeyCode();
            if(code==KeyEvent.KEYCODE_VOLUME_UP||code==KeyEvent.KEYCODE_VOLUME_DOWN){
                if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0){
                    if(cameraOpen){
                        pulseShutter();
                        snapPhoto();
                    }else if(page.equals("run")){
                        if(code==KeyEvent.KEYCODE_VOLUME_UP)command(MARK);
                        else command(PAUSE);
                    }
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration newConfig){
        super.onConfigurationChanged(newConfig);
        if(root!=null){
            int widthDp=newConfig.screenWidthDp;
            int sidePad=widthDp>=580?Math.max(20,(widthDp-520)/2):20;
            root.setPadding(dp(sidePad),0,dp(sidePad),dp(14)+insetBottom);
        }
        dismissLangPopup();
        if(cameraOpen)closeCameraOverlay(false);
        if(page.equals("home")&&dialog==null)home();
    }
    @Override public void onBackPressed(){
        if(langPopup!=null&&langPopup.isShowing()){dismissLangPopup();return;}
        if(openSwipeRow!=null){closeOpenSwipeRow(true);return;}
        if(cameraOpen){
            if(cameraMenuOpen){toggleCameraMenu();return;}
            closeCameraOverlay(true);return;
        }
        if(page.equals("detail"))backDetail();
        else if(page.equals("langpacks"))backFromLangPacks();
        else if(page.equals("settings"))home(ANIM_BACK);
        else if(page.equals("archive")&&selectMode){selectMode=false;selectedIds.clear();archive();}
        else if(page.equals("archive"))home(ANIM_BACK);
        else moveTaskToBack(true);
    }
    private void refresh(){
        if(isRecording()){
            if(!page.equals("run")||shown!=RECORDING){
                running(page.equals("home")?ANIM_MORPH:ANIM_NONE);
            }else if(lastPause!=paused){
                lastPause=paused;
                updatePauseDockButton();
            }
            if(shown==RECORDING){
                String tStr=Store.time(recorded);
                if(timer!=null)timer.setText(tStr);
                if(dotTimer!=null)dotTimer.setTimeText(tStr);
                if(cassetteReels!=null)cassetteReels.setSpinning(!paused);
                meter.showLive();
                if(!material){
                    state.setText((paused?tr("ПАУЗА ","PAUSE "):"REC ")+shortTime(recorded));
                    state.setTextColor(paused?muted:(dark?0xFFEAEAEF:fg));
                    if(recDotCore!=null)recDotCore.setBackground(shape(paused?muted:accent,4));
                    if(recDotHalo!=null)recDotHalo.setVisibility(paused?View.INVISIBLE:View.VISIBLE);
                    if(note!=null){
                        if(latestMark.isEmpty()){note.setVisibility(View.GONE);}
                        else{note.setVisibility(View.VISIBLE);note.setText(tr("МЕТКА ","MARK ")+shortMark(latestMark));}
                    }
                }else{
                    state.setText(paused?tr("Ⅱ  Пауза","Ⅱ  Paused"):tr("●  Идёт запись","●  Recording"));
                    state.setTextColor(paused?muted:danger);
                    if(note!=null){
                        if(latestMark.isEmpty()){note.setVisibility(View.GONE);}
                        else{note.setVisibility(View.VISIBLE);note.setText(tr("Метка · ","Mark · ")+shortMark(latestMark));}
                    }
                }
                if(photoBtnLabel!=null){
                    if(!material)photoBtnLabel.setText(photoCount>0?tr("ФОТО · ","PHOTO · ")+photoCount:tr("ФОТО","PHOTO"));
                    else photoBtnLabel.setText(photoCount>0?tr("Фото · ","Photo · ")+photoCount:tr("Фото","Photo"));
                }
                if(queueNote!=null){
                    int q=pendingCount();
                    queueNote.setVisibility(q>0?View.VISIBLE:View.GONE);
                    if(q>0)queueNote.setText(tr("В очереди на расшифровку: ","Queued for transcription: ")+q);
                }
                String s=preview.isEmpty()?tr("Жду речь…","Listening…"):preview;
                if(!s.contentEquals(wordsView.getText())){
                    wordsView.setText(s);
                    TextView tail=wordsView;
                    tail.post(()->{if(tail.getLayout()!=null)tail.scrollTo(0,Math.max(0,tail.getLayout().getHeight()-tail.getHeight()));});
                }
            }
        }else{
            if(cameraOpen)closeCameraOverlay(false);
            if(page.equals("run")){seen=version;Haptics.confirm(this);home(ANIM_MORPH);return;}
            if(jobBanner!=null){
                boolean busy=isProcessing();
                jobBanner.setVisibility(busy?View.VISIBLE:View.GONE);
                if(busy){
                    jobLabel.setText(activeBannerText(this));
                    jobProgress.setIndeterminate(workPercent==0);
                    jobProgress.setProgress(workPercent);
                }
            }
            if(seen!=version){
                seen=version;
                if(dialog==null){
                    if(page.equals("home")){home();return;}
                    if(page.equals("archive")&&!selectMode){archive();return;}
                    if(page.equals("detail")&&recordId.equals(currentId)){detail(recordId,false);return;}
                }
                if(!isProcessing()&&!status.isEmpty())toast(status);
            }
            if(prepared&&player!=null&&!scrubbing&&!waitingForSeek)updatePosition(player.getCurrentPosition());
        }
    }
    private void startPage(String where){startPage(where,ANIM_NONE);}
    private void startPage(String where,int anim){
        dismissLangPopup();
        if(!where.equals("run")&&cameraOpen)closeCameraOverlay(false);
        closeSheet();release();page=where;generation++;editMode=false;pendingSeekMs=-1;pendingSeekPlay=false;lastScrollTouch=0;base(anim);
        jobBanner=null;jobLabel=null;jobProgress=null;photoBtnLabel=null;queueNote=null;recPhotoStrip=null;recPhotoScroll=null;recPhotoBtnThumb=null;recPhotoBtnThumbWrap=null;recDotCore=null;recDotHalo=null;recPauseBtn=null;
        timer=null;dotTimer=null;cassetteReels=null;
        langPackList=null;activeDlBar=null;activeDlLabel=null;
        seekBadgeLeft=null;seekBadgeRight=null;seekAccSide=0;seekAccSec=0;
        if(seekBadgeHide!=null){ui.removeCallbacks(seekBadgeHide);seekBadgeHide=null;}
        if(!where.equals("run")){
            jobBanner=add(root,row());
            GradientDrawable jbBg=shape(card,material?20:22);
            if(!material)jbBg.setStroke(Math.max(1,dp(0.75f)),rule);
            jobBanner.setBackground(jbBg);
            pad(jobBanner,14,10,14,10);
            jobLabel=put(jobBanner,text("",13,fg),0,wrap,1);single(jobLabel);
            if(material)jobLabel.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            gap(jobBanner,12);
            jobProgress=put(jobBanner,new WavyProgressView(),material?118:84,18,0);
            hit(jobBanner,tr("Обработка","Processing"),()->{
                LinearLayout b=bottom(tr("Обработка","Processing"));
                String msg=activeBannerText(this);
                add(b,text(msg.isEmpty()?tr("Обработка…","Processing…"):msg,15,fg));
                gap(b,8);
                add(b,text(tr("Можно сразу начать новую запись — обработка продолжится после неё.",
                        "You can start a new recording right away — processing will resume afterwards."),13,muted));
                if(workPhase==CALL_SYNC){gap(b,14);pill(b,tr("Остановить очередь звонков","Stop call queue"),()->{callSyncSuppressed=true;command(STOP);closeSheet();});}
            });
            boolean busy=isProcessing();
            jobBanner.setVisibility(busy?View.VISIBLE:View.GONE);
            if(busy){
                jobLabel.setText(activeBannerText(this));
                jobProgress.setIndeterminate(workPercent==0);
                jobProgress.setProgress(workPercent);
            }
        }
    }
    private boolean exists(String id){return id!=null&&!id.isEmpty()&&!pendingDeletes.contains(id)&&PublicStore.hasRecord(this,id,Store.metadata(this,id));}
    private String shortTime(long ms){String t=Store.time(ms);return ms<3600000?t.substring(3):t;}
    private String shortMark(String m){return m!=null&&m.startsWith("00:")&&m.length()==8?m.substring(3):m;}
    private String date(JSONObject m){
        Date d=new Date(m.optLong("created"));
        return new SimpleDateFormat(isEn?"MMM d, HH:mm":"d MMM, HH:mm",isEn?Locale.US:new Locale("ru")).format(d).replace(".","");}
    private void index(){
        PublicStore.readIndex(this,isRecording()?recordingId:"",PublicStore.liveDownloadIds(this),entries,playableIds);
        if(!pendingDeletes.isEmpty()){
            entries.keySet().removeAll(pendingDeletes);
            playableIds.removeAll(pendingDeletes);
        }
        ids.clear();ids.addAll(entries.keySet());
        ids.sort((a,b)->{
            long ca=entries.get(a).optLong("created",0), cb=entries.get(b).optLong("created",0);
            int cmp=Long.compare(cb,ca);
            return cmp!=0?cmp:b.compareTo(a);
        });
    }
    private String name(JSONObject m){
        String raw=m.optString("title","Запись").trim();
        if(raw.isEmpty())return tr("Запись","Recording");
        String cleaned=raw.replaceFirst("\\s*·\\s*\\d{2}\\.\\d{2},\\s*\\d{2}[:\\-]\\d{2}$","").trim();
        String res=cleaned.isEmpty()?raw:cleaned;
        if(isEn&&"Запись".equals(res))return "Recording";
        return res;
    }
    private String subtitleLine(JSONObject m,String shownTitle){
        String course=Subjects.normalizeCourseName(m.optString("course",""));
        String courseShown=L10n.topic(isEn,course);
        String sub=m.optString("subtopic","").trim();
        String subShown=L10n.topic(isEn,sub);
        ArrayList<String> parts=new ArrayList<>();
        if(!course.equalsIgnoreCase(shownTitle)&&!courseShown.equalsIgnoreCase(shownTitle))parts.add(courseShown);
        if(!sub.isEmpty()&&!sub.equalsIgnoreCase(shownTitle)&&!subShown.equalsIgnoreCase(shownTitle)&&!sub.equalsIgnoreCase(course))parts.add(subShown);
        parts.add(date(m));
        return TextUtils.join(" · ",parts);
    }
    private String lang(){return LangPacks.languageName(language,isEn);}
    private int shortSide(){return Math.min(520,getResources().getConfiguration().screenWidthDp);}
    private int height(){return getResources().getConfiguration().screenHeightDp;}
    private Subjects.Item currentSubject(){return Subjects.selected(prefs);}
    private String appVersion(){
        try{return getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
        catch(Exception e){return "0.2.0";}
    }
    private void pickSubject(Runnable done){
        LinearLayout b=bottom(tr("Тема","Topic"),box->newSubjectRow(box,done));
        Subjects.Item active=currentSubject();
        for(Subjects.Item item:Subjects.load(prefs)){
            if(Subjects.NONE_ID.equals(item.id))continue;
            String shown=L10n.topic(isEn,item.name);
            LinearLayout r=item(b,item.id.equals(active.id)?"check":"layers",shown,null,()->{
                Subjects.select(prefs,item.id);
                closeSheet();
                done.run();
            });
            topicHold(r,item,done);
            action(r,"edit",tr("Переименовать тему · ","Rename topic · ")+shown,()->editSubjectSheet(item,done));
        }
        item(b,Subjects.NONE_ID.equals(active.id)?"check":"layers",L10n.topic(isEn,Subjects.NONE_NAME),null,()->{
            Subjects.select(prefs,Subjects.NONE_ID);
            closeSheet();done.run();
        });
    }
    private void newSubjectRow(LinearLayout box,Runnable done){
        View current=box.findViewWithTag("new-topic");
        if(current!=null){box.removeView(current);return;}
        LinearLayout editor=row();editor.setTag("new-topic");
        box.addView(editor,2,new LinearLayout.LayoutParams(fill,wrap));
        EditText name=field(put(editor,col(),0,wrap,1),tr("Название темы","Topic name"),"",false);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(48)});
        name.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        Runnable create=()->{
            String title=name.getText().toString().trim().replaceAll("\\s+"," ");
            if(title.isEmpty()){name.setError(tr("Введи название темы","Enter topic name"));return;}
            for(Subjects.Item existing:Subjects.load(prefs)){
                if(existing.name.equalsIgnoreCase(title)){name.setError(tr("Такая тема уже есть","Topic already exists"));return;}
            }
            if(Subjects.add(prefs,title)==null)return;
            closeSheet();done.run();
        };
        action(editor,"check",tr("Добавить тему","Add topic"),create);
        name.setOnEditorActionListener((v,actionId,event)->{
            if(actionId!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE)return false;
            create.run();return true;
        });
        focusField(name);
    }
    private void focusField(EditText field){
        field.requestFocus();
        field.postDelayed(()->{
            if(field.isAttachedToWindow())getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .showSoftInput(field,0);
        },180);
    }
    private void addSubjectSheet(Runnable done){
        newSubjectRow(bottom(tr("Новая тема","New topic")),done);
    }
    private void topicHold(View row,Subjects.Item sub,Runnable done){
        if(Subjects.isSpecial(sub.id))return;
        row.setOnLongClickListener(v->{
            String shown=L10n.topic(isEn,sub.name);
            LinearLayout panel=bottom(shown);
            option(panel,"edit",tr("Переименовать","Rename"),null,()->editSubjectSheet(sub,done));
            option(panel,"trash",tr("Удалить тему","Delete topic"),null,()->confirm(
                    tr("Удалить тему «"+shown+"»? Записи останутся в архиве.",
                            "Delete topic \""+shown+"\"? Recordings will remain in Archive."),()->{
                        Subjects.remove(prefs,sub.id);
                        if(sub.name.equals(filter)){filter="";subFilter="";}
                        done.run();
                    }));
            return true;
        });
    }
    private void editSubjectSheet(Subjects.Item sub,Runnable done){
        String oldName=sub.name;
        LinearLayout b=bottom(tr("Переименовать тему","Rename topic"));
        EditText input=field(b,tr("Название темы","Topic name"),oldName,false);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(48)});
        input.selectAll();
        focusField(input);
        gap(b,16);
        Runnable save=()->{
            String newName=input.getText().toString().trim().replaceAll("\\s+"," ");
            boolean renamed=!newName.equals(oldName);
            if(renamed&&!Subjects.rename(prefs,sub.id,newName)){input.setError(tr("Введи уникальное название","Enter a unique name"));return;}
            if(renamed){
                if(filter.equals(oldName))filter=newName;
                io.execute(()->{
                    int moved=PublicStore.renameSubjectRecords(this,oldName,newName,isRecording()?recordingId:"");
                    if(moved>0)ui.post(()->{
                        if(isDestroyed()||isRecording()||dialog!=null)return;
                        if(page.equals("archive"))archive();
                        else if(page.equals("home"))home();
                    });
                });
            }
            closeSheet();done.run();
        };
        pill(b,tr("Сохранить","Save"),save);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        input.setOnEditorActionListener((v,actionId,event)->{
            if(actionId!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE)return false;
            save.run();return true;
        });
    }
    private void dismissLangPopup(){
        if(langPopup!=null){
            try{langPopup.dismiss();}catch(Exception ignored){}
            langPopup=null;
        }
    }
    private void pickLanguage(View anchor,Runnable done){
        dismissLangPopup();
        List<LangPacks.LangOption> options=LangPacks.installedLanguages(this);
        if(anchor==null){
            LinearLayout b=bottom(tr("Язык речи","Speech language"));
            for(LangPacks.LangOption opt:options){
                option(b,language.equalsIgnoreCase(opt.code)?"check":"globe",opt.label(isEn),"",()->{
                    language=opt.code;prefs.edit().putString("language",opt.code).apply();done.run();
                });
            }
            option(b,"plus",tr("Другие языки…","More languages…"),tr("Скачать языковые пакеты","Download language packs"),()->{
                langPacksReturnPage=page;langPacksScreen(ANIM_FORWARD);
            });
            return;
        }
        LinearLayout cardBox=col();
        int popBgCol=material?blendColor(sheet,fg,dark?0.06f:0.0f):sheet;
        GradientDrawable bgShape=shape(popBgCol,18);
        bgShape.setStroke(Math.max(1,dp(0.8f)),rule);
        cardBox.setBackground(bgShape);
        pad(cardBox,6,6,6,6);
        int popW=dp(216);
        ScrollView sv=new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout list=col();
        sv.addView(list);
        if(options.size()>6){
            cardBox.addView(sv,new LinearLayout.LayoutParams(fill,dp(270)));
        }else{
            cardBox.addView(sv,new LinearLayout.LayoutParams(fill,wrap));
        }
        PopupWindow pw=new PopupWindow(cardBox,popW,wrap,true);
        pw.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(14));
        pw.setOnDismissListener(()->{if(langPopup==pw)langPopup=null;});
        for(LangPacks.LangOption opt:options){
            boolean active=language.equalsIgnoreCase(opt.code);
            String label=opt.label(isEn);
            LinearLayout r=put(list,row(),fill,44,0);
            pad(r,12,0,12,0);
            if(active&&material)r.setBackground(shape(tonalBg,12));
            put(r,icon(active?"check":"globe",17,active?(material?tonalFg:accentText):muted),20,20,0);
            gap(r,10);
            TextView t=put(r,text(label,14,active?(material?tonalFg:fg):muted),0,wrap,1);single(t);
            if(active)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            hit(r,label,()->{
                pw.dismiss();
                if(!language.equalsIgnoreCase(opt.code)){
                    language=opt.code;
                    prefs.edit().putString("language",opt.code).apply();
                    done.run();
                }
            });
            r.setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf(dark?0x30ffffff:0x20000000),null,shape(Color.WHITE,12)));
        }
        if(dialog==null){
            line(cardBox);
            LinearLayout moreRow=put(cardBox,row(),fill,44,0);
            pad(moreRow,12,0,12,0);
            put(moreRow,icon("plus",16,accentText),20,20,0);
            gap(moreRow,10);
            TextView mt=put(moreRow,text(tr("Другие языки…","More languages…"),14,accentText),0,wrap,1);single(mt);
            hit(moreRow,tr("Другие языки","More languages"),()->{
                pw.dismiss();
                langPacksReturnPage=page;
                langPacksScreen(ANIM_FORWARD);
            });
        }
        langPopup=pw;
        int xOff=anchor.getWidth()-popW;
        pw.showAsDropDown(anchor,xOff,dp(6));
        cardBox.setPivotX(popW);
        cardBox.setPivotY(0f);
        cardBox.setAlpha(0f);
        cardBox.setScaleX(0.92f);
        cardBox.setScaleY(0.92f);
        cardBox.setTranslationY(-dp(6));
        cardBox.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(150).setInterpolator(EASE).start();
    }
    private void pickAppLanguage(View anchor){
        dismissLangPopup();
        LinearLayout cardBox=col();
        int popBgCol=material?blendColor(sheet,fg,dark?0.06f:0.0f):sheet;
        GradientDrawable bgShape=shape(popBgCol,18);
        bgShape.setStroke(Math.max(1,dp(0.8f)),rule);
        cardBox.setBackground(bgShape);
        pad(cardBox,6,6,6,6);
        int popW=dp(204);
        PopupWindow pw=new PopupWindow(cardBox,popW,wrap,true);
        pw.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(14));
        pw.setOnDismissListener(()->{if(langPopup==pw)langPopup=null;});
        String cur=L10n.mode(prefs);
        String[][] modes={
                {L10n.MODE_SYSTEM,tr("Системный","System")},
                {L10n.MODE_RU,"Русский"},
                {L10n.MODE_EN,"English"}
        };
        for(String[] item:modes){
            boolean active=cur.equals(item[0]);
            LinearLayout r=put(cardBox,row(),fill,44,0);
            pad(r,12,0,12,0);
            if(active&&material)r.setBackground(shape(tonalBg,12));
            put(r,icon(active?"check":"globe",17,active?(material?tonalFg:accentText):muted),20,20,0);
            gap(r,10);
            TextView t=put(r,text(item[1],14,active?(material?tonalFg:fg):muted),0,wrap,1);single(t);
            if(active)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            hit(r,item[1],()->{
                pw.dismiss();
                if(!cur.equals(item[0])){
                    L10n.setMode(prefs,item[0]);
                    Shortcuts.sync(this,L10n.isEn(prefs));
                    Haptics.tick(this);
                    settingsScreen(ANIM_FADE);
                }
            });
            r.setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf(dark?0x30ffffff:0x20000000),null,shape(Color.WHITE,12)));
        }
        langPopup=pw;
        int xOff=anchor!=null?anchor.getWidth()-popW:0;
        pw.showAsDropDown(anchor,xOff,dp(6));
        cardBox.setPivotX(popW);
        cardBox.setPivotY(0f);
        cardBox.setAlpha(0f);
        cardBox.setScaleX(0.92f);
        cardBox.setScaleY(0.92f);
        cardBox.setTranslationY(-dp(6));
        cardBox.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(150).setInterpolator(EASE).start();
    }
    private void pickStyle(View anchor){
        dismissLangPopup();
        LinearLayout cardBox=col();
        int popBgCol=material?blendColor(sheet,fg,dark?0.06f:0.0f):sheet;
        GradientDrawable bgShape=shape(popBgCol,18);
        bgShape.setStroke(Math.max(1,dp(0.8f)),rule);
        cardBox.setBackground(bgShape);
        pad(cardBox,6,6,6,6);
        int popW=dp(236);
        PopupWindow pw=new PopupWindow(cardBox,popW,wrap,true);
        pw.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(14));
        pw.setOnDismissListener(()->{if(langPopup==pw)langPopup=null;});
        String cur=styleMode();
        String[][] styles={
                {STYLE_MATERIAL,"Material You",tr("Динамические цвета Android","Dynamic Android colors")},
                {STYLE_NOTHING,"Nothing",tr("Точечная матрица и OLED","Dot-matrix & OLED")}
        };
        for(int si=0;si<styles.length;si++){
            String[] st=styles[si];
            if(si>0)gap(cardBox,2);
            boolean active=cur.equals(st[0]);
            LinearLayout r=put(cardBox,row(),fill,52,0);
            pad(r,12,4,12,4);
            if(active&&material)r.setBackground(shape(tonalBg,12));
            put(r,icon(active?"check":"palette",17,active?(material?tonalFg:accentText):muted),20,20,0);
            gap(r,10);
            LinearLayout colLbl=put(r,col(),0,wrap,1);
            TextView t=add(colLbl,text(st[1],14,active?(material?tonalFg:fg):muted));single(t);
            if(active)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            TextView s=add(colLbl,text(st[2],11,active&&material?tonalFg:muted));single(s);
            if(active&&material)s.setAlpha(0.8f);
            hit(r,st[1],()->{
                pw.dismiss();
                if(!cur.equals(st[0])){
                    prefs.edit().putString(PREF_STYLE,st[0]).apply();
                    AppIcon.apply(this,prefs,st[0]);
                    Haptics.click(this);
                    settingsScreen(ANIM_FADE);
                }
            });
            r.setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf(dark?0x30ffffff:0x20000000),null,shape(Color.WHITE,12)));
        }
        langPopup=pw;
        int xOff=anchor!=null?anchor.getWidth()-popW:0;
        pw.showAsDropDown(anchor,xOff,dp(6));
        cardBox.setPivotX(popW);cardBox.setPivotY(0f);
        cardBox.setAlpha(0f);cardBox.setScaleX(0.92f);cardBox.setScaleY(0.92f);
        cardBox.setTranslationY(-dp(6));
        cardBox.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(150).setInterpolator(EASE).start();
    }
    private void pickAppIcon(View anchor){
        dismissLangPopup();
        LinearLayout cardBox=col();
        int popBgCol=material?blendColor(sheet,fg,dark?0.06f:0.0f):sheet;
        GradientDrawable bgShape=shape(popBgCol,18);
        bgShape.setStroke(Math.max(1,dp(0.8f)),rule);
        cardBox.setBackground(bgShape);
        pad(cardBox,6,6,6,6);
        int popW=dp(240);
        PopupWindow pw=new PopupWindow(cardBox,popW,wrap,true);
        pw.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(14));
        pw.setOnDismissListener(()->{if(langPopup==pw)langPopup=null;});
        String cur=AppIcon.mode(prefs);
        String[][] icons={
                {AppIcon.ICON_MATERIAL,"Material 3 Expressive",tr("Капсульная волна + Themed Icon","Capsule wave + Themed Icon")},
                {AppIcon.ICON_NOTHING,"Nothing",tr("Точечная матрица на чёрном","Dot-matrix on OLED black")}
        };
        for(int ii=0;ii<icons.length;ii++){
            String[] ic=icons[ii];
            if(ii>0)gap(cardBox,2);
            boolean active=cur.equals(ic[0]);
            LinearLayout r=put(cardBox,row(),fill,52,0);
            pad(r,12,4,12,4);
            if(active&&material)r.setBackground(shape(tonalBg,12));
            put(r,icon(active?"check":"app_icon",17,active?(material?tonalFg:accentText):muted),20,20,0);
            gap(r,10);
            LinearLayout colLbl=put(r,col(),0,wrap,1);
            TextView t=add(colLbl,text(ic[1],14,active?(material?tonalFg:fg):muted));single(t);
            if(active)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            TextView s=add(colLbl,text(ic[2],11,active&&material?tonalFg:muted));single(s);
            if(active&&material)s.setAlpha(0.8f);
            hit(r,ic[1],()->{
                pw.dismiss();
                if(!cur.equals(ic[0])){
                    AppIcon.apply(this,prefs,ic[0]);
                    Haptics.click(this);
                    toast(tr("Иконка обновится на рабочем столе","App icon will update on home screen"));
                    settingsScreen();
                }
            });
            r.setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf(dark?0x30ffffff:0x20000000),null,shape(Color.WHITE,12)));
        }
        langPopup=pw;
        int xOff=anchor!=null?anchor.getWidth()-popW:0;
        pw.showAsDropDown(anchor,xOff,dp(6));
        cardBox.setPivotX(popW);cardBox.setPivotY(0f);
        cardBox.setAlpha(0f);cardBox.setScaleX(0.92f);cardBox.setScaleY(0.92f);
        cardBox.setTranslationY(-dp(6));
        cardBox.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(150).setInterpolator(EASE).start();
    }
    private void selectors(LinearLayout box,Runnable done){
        if(!material){
            // Nothing Concept 1 centered sleek micro-pills (borderless, no clutter chevron): [ NO TOPIC ]  [ RU ]
            LinearLayout r=add(box,row());r.setGravity(CENTER);pad(r,12,22,12,4);
            String topicTxt=L10n.topic(isEn,currentSubject().name).toUpperCase(Locale.ROOT);
            LinearLayout tPill=row();tPill.setGravity(CENTER);
            tPill.setBackground(shape(dim,15));pad(tPill,13,5,13,5);
            TextView tt=text(topicTxt,11f,dark?0xFFBDBDC2:fg);tt.setTypeface(Typeface.MONOSPACE);tt.setLetterSpacing(0.07f);single(tt);
            tt.setMaxWidth(dp(Math.max(120,shortSide()-190)));
            addInline(tPill,tt);
            if(done!=null)hit(tPill,topicTxt,()->pickSubject(done));
            put(r,tPill,wrap,wrap,0);
            gap(r,10);
            final LinearLayout[] langAnchor={null};
            String codeTxt=language.toUpperCase(Locale.ROOT);
            LinearLayout lPill=row();lPill.setGravity(CENTER);
            lPill.setBackground(shape(dark?0xFFECECEE:fg,15));pad(lPill,13,5,13,5);
            TextView lt=text(codeTxt,11f,dark?0xFF141416:bg);
            lt.setTypeface(Typeface.create(Typeface.MONOSPACE,Typeface.BOLD));lt.setLetterSpacing(0.06f);
            addInline(lPill,lt);
            langAnchor[0]=lPill;
            if(done!=null)hit(lPill,lang(),()->pickLanguage(langAnchor[0],done));
            put(r,lPill,wrap,wrap,0);
            return;
        }
        // Material 3 Expressive sleek centered pill selectors (Concept A): [ No topic v ]  [ Russian v ]
        LinearLayout r=add(box,row());r.setGravity(CENTER);pad(r,14,14,14,6);
        LinearLayout tChip=row();tChip.setGravity(CENTER);
        tChip.setBackground(shape(dim,18));pad(tChip,13,6,10,6);
        String tName=L10n.topic(isEn,currentSubject().name);
        TextView tv=text(tName,13,fg);tv.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));single(tv);
        tv.setMaxWidth(dp(Math.max(110,shortSide()-220)));
        addInline(tChip,tv);
        if(done!=null){gap(tChip,3);put(tChip,icon("down",13,muted),13,13,0);hit(tChip,tName,()->pickSubject(done));}
        put(r,tChip,wrap,wrap,0);
        gap(r,10);
        final LinearLayout[] langAnchor={null};
        LinearLayout lChip=row();lChip.setGravity(CENTER);
        lChip.setBackground(shape(primary,18));pad(lChip,13,6,10,6);
        TextView lv=text(lang(),13,onPrimary);lv.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));single(lv);
        addInline(lChip,lv);
        langAnchor[0]=lChip;
        if(done!=null){gap(lChip,3);put(lChip,icon("down",13,onPrimary),13,13,0);hit(lChip,lang(),()->pickLanguage(langAnchor[0],done));}
        put(r,lChip,wrap,wrap,0);
    }
    private boolean batteryUnrestricted(){
        PowerManager pm=getSystemService(PowerManager.class);
        return pm!=null&&pm.isIgnoringBatteryOptimizations(getPackageName());
    }
    private void batterySheet(){
        boolean ok=batteryUnrestricted();
        LinearLayout b=bottom(tr("Работа в фоне","Background battery"));
        add(b,text(ok
                ?tr("Ограничения батареи отключены — Umarell сможет вести длинную запись и расшифровку с выключенным экраном.",
                    "Battery restrictions are disabled — Umarell can record and transcribe with the screen off.")
                :tr("Чтобы система не останавливала длинную запись и расшифровку с выключенным экраном, разреши для Umarell работу в фоне без ограничений (высокое фоновое энергопотребление).",
                    "To prevent Android from stopping long recordings or transcription with the screen off, allow unrestricted background battery usage for Umarell."),
                14,fg));
        gap(b,16);
        pill(b,tr("Настройки Umarell","Umarell app settings"),()->{
            closeSheet();
            try{
                internalActivityLaunch=true;
                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package",getPackageName(),null)));
            }catch(Exception e){internalActivityLaunch=false;toast(tr("Не удалось открыть настройки","Failed to open settings"));}
        });
        option(b,"gear",tr("Список оптимизации батареи","Battery optimization list"),null,()->{
            try{internalActivityLaunch=true;startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));}
            catch(Exception e){internalActivityLaunch=false;toast(tr("Открой раздел «Батарея» в настройках телефона","Open Battery settings on your phone"));}
        });
    }
    private void firstRunBatterySheet(){
        LinearLayout b=bottom(tr("Настрой работу в фоне","Set up background battery"));
        add(b,text(tr("Чтобы система не останавливала длинную запись и расшифровку с выключенным экраном, разреши для Umarell работу в фоне без ограничений (высокое фоновое энергопотребление).",
                "To prevent Android from stopping long recordings or transcription with the screen off, allow unrestricted background battery usage for Umarell."),14,fg));
        gap(b,16);
        pill(b,tr("Открыть настройки Umarell","Open Umarell settings"),()->{
            closeSheet();
            try{
                internalActivityLaunch=true;
                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package",getPackageName(),null)));
            }catch(Exception e){internalActivityLaunch=false;toast(tr("Не удалось открыть настройки","Failed to open settings"));}
        });
        option(b,"clock",tr("Настроить позже","Later"),tr("Всегда доступно в Настройки → Работа в фоне","Always available in Settings → Background battery"),this::closeSheet);
    }
    private void audioFormatSheet(){
        boolean m4a=PublicStore.preferM4a(this);
        LinearLayout b=bottom(tr("Формат аудио","Audio format"));
        option(b,m4a?"check":"voice",tr("M4A (рекомендуется)","M4A (recommended)"),tr("Компактный AAC (~15–30 МБ за 1.5 ч), удобно пересылать","Compact AAC (~15–30 MB per 1.5 h), easy to share"),()->{
            prefs.edit().putString(PublicStore.PREF_FORMAT,"m4a").apply();
            if(page.equals("settings"))settingsScreen();
        });
        option(b,!m4a?"check":"voice",tr("WAV (без потерь)","WAV (lossless)"),tr("Максимальный размер (~175 МБ за 1.5 ч)","Uncompressed (~175 MB per 1.5 h)"),()->{
            prefs.edit().putString(PublicStore.PREF_FORMAT,"wav").apply();
            if(page.equals("settings"))settingsScreen();
        });
    }
    private void folderSheet(){
        LinearLayout b=bottom(tr("Папка с файлами","Files folder"));
        String where=Build.VERSION.SDK_INT>=29
                ?PublicStore.DISPLAY_PATH+"/"+tr("<Тема>/","<Topic>/")
                :"Android/data/"+getPackageName()+"/files/Documents/Umarell/"+tr("<Тема>/","<Topic>/");
        add(b,text(tr("Аудиозаписи (.m4a / .wav) и расшифровки (.txt) сохраняются в папке:\n"+where+"\n\n"
                +"Файлы хранятся в одном экземпляре без дублирования. Переименование, смена темы, правка текста и удаление синхронизируются с папкой.",
                "Audio recordings (.m4a / .wav) and transcripts (.txt) are saved in:\n"+where+"\n\n"
                +"Files are stored without duplication. Renaming, moving topics, editing text, and deleting stay synced with this folder."),
                14,fg));
        gap(b,16);
        pill(b,tr("Открыть «Загрузки»","Open Downloads"),()->{
            closeSheet();
            try{internalActivityLaunch=true;startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));}
            catch(Exception e){internalActivityLaunch=false;toast(tr("Открой папку "+PublicStore.DISPLAY_PATH+" в проводнике","Open "+PublicStore.DISPLAY_PATH+" in your file manager"));}
        });
    }
    private void pickCallFolder(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        i.putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                Uri.parse("content://com.android.externalstorage.documents/document/primary%3ARecordings"));
        try{internalActivityLaunch=true;startActivityForResult(i,PICK_CALL_DIR);}
        catch(ActivityNotFoundException e){internalActivityLaunch=false;toast(tr("Не удалось открыть выбор папки","Cannot open folder picker"));}
    }
    private void callSyncSheet(){
        boolean on=CallSync.isEnabled(this);
        LinearLayout b=bottom(tr("Автоимпорт звонков","Call auto-import"));
        if(!CallSync.needsConfirmation(this))add(b,text(on
                ?tr("Папка подключена: "+CallSync.folderLabel(this)+"\n\nНовые записи звонков автоматически расшифровываются в тему «Звонки» с подтемами по именам контактов и «Неизвестные».",
                    "Connected folder: "+CallSync.folderLabel(this)+"\n\nNew call recordings are transcribed automatically into \"Calls\" grouped by contact name and \"Unknown\".")
                :tr("Выбери папку, куда телефон сохраняет записи звонков (обычно внутри Recordings или Call). Затем выбери, какие звонки нужно расшифровать.",
                    "Choose the folder where your phone saves call recordings (usually inside Recordings or Call), then pick which calls to transcribe."),
                14,fg));
        gap(b,16);
        if(on){
            pill(b,tr("Проверить новые звонки","Check for new calls"),()->{
                closeSheet();
                callSyncSuppressed=false;
                startCallSync(0);
            });
            gap(b,6);
            option(b,"folder",tr("Сменить папку звонков","Change calls folder"),CallSync.folderLabel(this),this::pickCallFolder);
            option(b,"import",tr("Импортировать старые звонки","Import older calls"),tr("Выбрать сколько старых файлов расшифровать","Choose how many older files to transcribe"),
                    ()->previewCalls(CallSync.treeUri(this),false));
            option(b,"close",tr("Отключить автоимпорт","Disable auto-import"),null,()->{
                CallSync.disable(this);
                toast(tr("Автоимпорт звонков отключён","Call auto-import disabled"));
                if(page.equals("settings"))settingsScreen();
            });
        }else if(CallSync.needsConfirmation(this)){
            add(b,text(tr("Автоимпорт приостановлен. После обновления подтверди режим для папки «"+CallSync.folderLabel(this)+"».",
                    "Auto-import paused. Please confirm mode for folder \""+CallSync.folderLabel(this)+"\"."),14,fg));gap(b,14);
            pill(b,tr("Выбрать режим","Choose mode"),()->previewCalls(CallSync.treeUri(this),false));
            option(b,"folder",tr("Сменить папку","Change folder"),null,this::pickCallFolder);
            option(b,"close",tr("Отключить автоимпорт","Disable auto-import"),null,()->{CallSync.disable(this);if(page.equals("settings"))settingsScreen();});
        }else{
            pill(b,tr("Выбрать папку звонков","Choose calls folder"),()->{closeSheet();pickCallFolder();});
        }
    }
    private void previewCalls(Uri tree,boolean newGrant){
        List<CallSync.CallEntry> preview=new ArrayList<>();
        process(tr("Проверяю папку звонков","Scanning calls folder"),()->{
            preview.addAll(CallSync.listFromTree(this,tree,true));
            return null;
        },f->callImportModeSheet(tree,newGrant,preview));
    }
    private void callImportModeSheet(Uri tree,boolean newGrant,List<CallSync.CallEntry> preview){
        int total=preview.size();
        LinearLayout b=bottom(tr("Выбери режим импорта","Choose import mode"));
        add(b,text(tr("Папка: "+CallSync.folderLabel(tree)+"\nНайдено записей: "+total+". Если закрыть это окно, настройки не изменятся.",
                "Folder: "+CallSync.folderLabel(tree)+"\nFound recordings: "+total+". Closing this sheet leaves settings unchanged."),14,fg));
        gap(b,14);
        option(b,"bolt",tr("Только новые звонки","New calls only"),tr("Пропустить все записи, которые уже есть в папке","Skip files already in the folder"),
                ()->confirmCalls(tree,newGrant,preview,0));
        if(total>0){
            if(total>10)option(b,"clock",tr("Последние 10 и все новые","Latest 10 and new"),tr("Импортировать 10 последних звонков","Import the 10 most recent calls"),
                    ()->confirmCalls(tree,newGrant,preview,10));
            option(b,"import",tr("Все записи ("+total+") и новые","All ("+total+") and new"),tr("Очередь можно остановить в любой момент","You can stop the queue anytime"),
                    ()->confirmCalls(tree,newGrant,preview,total));
        }
    }
    private void confirmCalls(Uri tree,boolean newGrant,List<CallSync.CallEntry> preview,int recent){
        process(tr("Сохраняю режим импорта","Saving import mode"),()->{
            CallSync.configure(this,tree,preview,recent,newGrant);
            return null;
        },f->{
            callSyncSuppressed=false;
            if(page.equals("settings"))settingsScreen();
            if(recent>0)startCallSync(recent);
            else toast(tr("Автоимпорт включён · только новые звонки","Auto-import enabled · new calls only"));
        });
    }
    private void startCallSync(int limit){
        if(working){toast(tr("Дождись завершения операции","Wait for the current operation to finish"));return;}
        closeSheet();release();
        Intent intent=new Intent(this,RecordingService.class).setAction(SYNC_CALLS)
                .putExtra("limit",limit);
        try{startForegroundService(intent);}catch(Exception e){toast(RecordingService.reason(e));}
    }
    private void settingsScreen(){settingsScreen(ANIM_NONE);}
    private void settingsScreen(int anim){
        startPage("settings",anim);
        head(tr("Настройки","Settings"),()->home(ANIM_BACK));

        // Group 1: Appearance (4 modular items)
        LinearLayout g1=settingsGroup(tr("Оформление","Appearance"));
        final LinearLayout[] styleRef={null};
        styleRef[0]=settingsRow(g1,0,4,"palette",tr("Стиль интерфейса","Interface style"),
                material?tr("Material You · Expressive","Material You · Expressive"):null,
                material?null:"Nothing",
                ()->pickStyle(styleRef[0]));
        final LinearLayout[] iconRef={null};
        boolean isMatIcon=AppIcon.ICON_MATERIAL.equals(AppIcon.mode(prefs));
        iconRef[0]=settingsRow(g1,1,4,"app_icon",tr("Иконка приложения","App icon"),
                material?(isMatIcon?"Material 3 Expressive":"Nothing"):null,
                material?null:(isMatIcon?"Material 3":"Nothing"),
                ()->pickAppIcon(iconRef[0]));
        settingsToggleRow(g1,2,4,"moon",tr("Тёмная тема","Dark theme"),null,dark,()->{
            prefs.edit().putBoolean("night",!dark).apply();Haptics.tick(this);settingsScreen(ANIM_FADE);
        });
        final LinearLayout[] appLangRef={null};
        appLangRef[0]=settingsRow(g1,3,4,"globe",tr("Язык приложения","App language"),
                material?L10n.modeLabel(prefs):null,
                material?null:L10n.shortModeLabel(prefs),
                ()->pickAppLanguage(appLangRef[0]));

        gap(root,16);
        // Group 2: Recording & speech (4 modular items)
        LinearLayout g2=settingsGroup(tr("Запись и речь","Recording & speech"));
        String fmtShort=PublicStore.preferM4a(this)?"M4A":"WAV";
        settingsRow(g2,0,4,"voice",tr("Формат аудио","Audio format"),
                material?(PublicStore.preferM4a(this)?tr("M4A · компактно (по умолчанию)","M4A · compact (default)"):tr("WAV · без потерь","WAV · lossless")):null,
                material?null:fmtShort,
                this::audioFormatSheet);
        final LinearLayout[] langRowRef={null};
        langRowRef[0]=settingsRow(g2,1,4,"mic",tr("Язык речи","Speech language"),
                material?lang():null,
                material?null:lang(),
                ()->pickLanguage(langRowRef[0],this::settingsScreen));
        int extraPacks=LangPacks.extraPackFiles(this).size();
        int totalPacks=1+extraPacks;
        int totalLangs=LangPacks.installedLanguages(this).size();
        String packsDesc=isEn?(totalPacks+(totalPacks==1?" pack · ":" packs · ")+totalLangs+" languages")
                :(tr("Пакетов: "+totalPacks+" · языков: "+totalLangs,""));
        settingsRow(g2,2,4,"import",tr("Языковые пакеты","Language packs"),
                material?packsDesc:null,
                material?null:totalLangs+" / 75",
                ()->{langPacksReturnPage="settings";langPacksScreen(ANIM_FORWARD);});
        settingsRow(g2,3,4,"layers",tr("Темы","Topics"),
                material?tr("Удерживай тему для управления","Long-press a topic to manage"):null,
                material?null:String.valueOf(Math.max(0,Subjects.load(prefs).size()-1)),
                ()->pickSubject(this::settingsScreen));

        gap(root,16);
        // Group 3: Controls (2 modular items)
        LinearLayout g3=settingsGroup(tr("Управление","Controls"));
        boolean hapticsOn=Haptics.isEnabled(prefs);
        settingsToggleRow(g3,0,2,"vibrate",tr("Тактильный отклик","Haptic feedback"),null,hapticsOn,()->{
            boolean next=!Haptics.isEnabled(prefs);
            Haptics.setEnabled(prefs,next);
            if(next)Haptics.click(this);
            settingsScreen();
        });
        boolean volOn=prefs.getBoolean(PREF_VOL_KEYS,true);
        settingsToggleRow(g3,1,2,"volume",tr("Кнопки громкости","Volume buttons"),
                material?(volOn?tr("Затвор камеры, метка и пауза","Camera shutter, mark & pause"):tr("Выключены","Off")):null,volOn,()->{
            boolean next=!prefs.getBoolean(PREF_VOL_KEYS,true);
            prefs.edit().putBoolean(PREF_VOL_KEYS,next).apply();
            Haptics.tick(this);
            settingsScreen();
        });

        gap(root,16);
        // Group 4: Files & background (3 modular items)
        LinearLayout g4=settingsGroup(tr("Файлы и работа в фоне","Files & background"));
        settingsRow(g4,0,3,"import",tr("Автоимпорт звонков","Call auto-import"),CallSync.isEnabled(this)?tr("Включён · ","On · ")+CallSync.folderLabel(this):
                CallSync.needsConfirmation(this)?tr("Приостановлен · выбери режим","Paused · choose mode"):tr("Выключен · настроить папку","Off · pick folder"),null,this::callSyncSheet);
        settingsRow(g4,1,3,"folder",tr("Папка с файлами","Files folder"),PublicStore.DISPLAY_PATH+tr(" · аудио и текст"," · audio & text"),null,this::folderSheet);
        settingsRow(g4,2,3,"bolt",tr("Работа в фоне","Background battery"),batteryUnrestricted()?tr("Высокое энергопотребление разрешено","Unrestricted battery allowed"):tr("Разрешить фоновое энергопотребление","Allow unrestricted background usage"),null,this::batterySheet);

        gap(root,16);
        // Group 5: About (1 item)
        LinearLayout g5=settingsGroup(tr("О приложении","About"));
        settingsRow(g5,0,1,"text","Umarell "+appVersion(),tr("Распознавание на устройстве · Лицензии","On-device recognition · Licenses"),null,()->{
            LinearLayout info=bottom(tr("Об Umarell","About Umarell"));
            for(String file:new String[]{"NOTICE.txt","SILERO-LICENSE.txt","LICENSE"}){
                try(InputStream s=getAssets().open("licenses/"+file);ByteArrayOutputStream o=new ByteArrayOutputStream()){
                    Materials.copy(s,o);add(info,text(o.toString("UTF-8"),13,fg));gap(info,14);
                }catch(Exception ignored){}
            }
        });
        gap(root,12);
    }
    private void backFromLangPacks(){
        if("home".equals(langPacksReturnPage))home(ANIM_BACK);
        else settingsScreen(ANIM_BACK);
    }
    private void langPacksScreen(){langPacksScreen(ANIM_NONE);}
    private void langPacksScreen(int anim){
        startPage("langpacks",anim);
        LinearLayout h=head(tr("Языковые пакеты","Language packs"),this::backFromLangPacks);
        if(material){
            View imp=put(h,icon("import",19,tonalFg),40,40,0);
            imp.setBackground(shape(tonalBg,20));
            hit(imp,tr("Импорт .tzf / .tzf.gz","Import .tzf / .tzf.gz"),this::importLangPackFile);
        }else{
            action(h,"import",tr("Импорт .tzf / .tzf.gz","Import .tzf / .tzf.gz"),this::importLangPackFile);
        }
        TextView hint=add(root,text(tr(
                "Распознавание работает полностью оффлайн. Интернет используется только при скачивании пакетов с HuggingFace.",
                "Recognition runs 100% offline. Internet is only used when downloading language packs from HuggingFace."),13,muted));
        pad(hint,4,0,4,12);
        EditText search=field(root,tr("Поиск языка…","Search language…"),langPackQuery,false);
        GradientDrawable sBg=shape(card,24);if(!material)sBg.setStroke(Math.max(1,dp(0.8f)),rule);
        search.setBackground(sBg);
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        gap(root,12);
        langPackList=add(root,col());
        renderLangPacks();
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){langPackQuery=s.toString();renderLangPacks();}
        });
    }
    private void renderLangPacks(){
        if(langPackList==null)return;
        langPackList.removeAllViews();
        activeDlBar=null;activeDlLabel=null;
        String q=langPackQuery.trim().toLowerCase(Locale.ROOT);
        ArrayList<LangPacks.Pack> installed=new ArrayList<>();
        ArrayList<LangPacks.Pack> available=new ArrayList<>();
        HashSet<String> knownIds=new HashSet<>();
        for(LangPacks.Pack p:LangPacks.CATALOG){
            knownIds.add(p.id);
            if(!q.isEmpty()&&!(p.nameRu+" "+p.nameEn+" "+p.id).toLowerCase(Locale.ROOT).contains(q))continue;
            if(LangPacks.isInstalled(this,p.id))installed.add(p);
            else available.add(p);
        }
        // Also show any custom imported .tzf packs not in catalog
        ArrayList<File> customFiles=new ArrayList<>();
        for(File f:LangPacks.extraPackFiles(this)){
            String id=f.getName().substring(0,f.getName().length()-4);
            if(knownIds.contains(id))continue;
            if(!q.isEmpty()&&!id.toLowerCase(Locale.ROOT).contains(q))continue;
            customFiles.add(f);
        }
        int instTotal=installed.size()+customFiles.size();
        if(instTotal>0){
            TextView lbl=add(langPackList,material?text(tr("Установлено","Installed"),13,accentText):mono(tr("УСТАНОВЛЕНО","INSTALLED"),11,muted));
            if(material)lbl.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            else lbl.setLetterSpacing(0.10f);
            pad(lbl,material?16:12,4,8,8);
            LinearLayout box=add(langPackList,col());
            if(!material){
                GradientDrawable bBg=shape(card,22);
                if(!dark)bBg.setStroke(Math.max(1,dp(0.5f)),0xFFEBEAE6);
                box.setBackground(bBg);pad(box,14,4,14,4);
            }
            int idx=0;
            for(LangPacks.Pack p:installed){
                if(idx>0){if(material)gap(box,3);else line(box);}
                String sub=p.builtIn
                        ?tr("Встроен в приложение","Built into the app")
                        :android.text.format.Formatter.formatShortFileSize(this,LangPacks.packFile(this,p.id).length())+" · "+p.id;
                LinearLayout r=item(box,"check",p.label(isEn),sub,null);
                if(material){r.setBackground(segmentedBg(idx,instTotal,card));pad(r,16,11,14,11);}
                if(!p.builtIn){
                    action(r,"trash",tr("Удалить пакет","Delete pack"),()->confirm(
                            tr("Удалить языковой пакет «"+p.label(isEn)+"»?",
                               "Delete language pack \""+p.label(isEn)+"\"?"),()->{
                                LangPacks.deletePack(this,p.id);
                                if(!LangPacks.isLanguageAvailable(this,language)){
                                    language=isEn?"en":"ru";
                                    prefs.edit().putString("language",language).apply();
                                }
                                toast(tr("Пакет удалён","Pack deleted"));
                                renderLangPacks();
                            }));
                }
                idx++;
            }
            for(File cf:customFiles){
                if(idx>0){if(material)gap(box,3);else line(box);}
                String cid=cf.getName().substring(0,cf.getName().length()-4);
                String langsDesc="";
                try{langsDesc=TextUtils.join(", ",LangPacks.readTzfLanguages(cf));}catch(Exception ignored){}
                String sub=android.text.format.Formatter.formatShortFileSize(this,cf.length())+(langsDesc.isEmpty()?"":" · "+langsDesc);
                LinearLayout r=item(box,"check",cid,sub,null);
                if(material){r.setBackground(segmentedBg(idx,instTotal,card));pad(r,16,11,14,11);}
                action(r,"trash",tr("Удалить пакет","Delete pack"),()->confirm(
                        tr("Удалить языковой пакет «"+cid+"»?","Delete language pack \""+cid+"\"?"),()->{
                            LangPacks.deletePack(this,cid);
                            if(!LangPacks.isLanguageAvailable(this,language)){
                                language=isEn?"en":"ru";
                                prefs.edit().putString("language",language).apply();
                            }
                            toast(tr("Пакет удалён","Pack deleted"));
                            renderLangPacks();
                        }));
                idx++;
            }
            gap(langPackList,16);
        }
        if(!available.isEmpty()){
            TextView lbl=add(langPackList,material?text(tr("Доступны для скачивания","Available to download"),13,accentText):mono(tr("ДОСТУПНЫ ДЛЯ СКАЧИВАНИЯ","AVAILABLE TO DOWNLOAD"),11,muted));
            if(material)lbl.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            else lbl.setLetterSpacing(0.10f);
            pad(lbl,material?16:12,4,8,8);
            LinearLayout box=add(langPackList,col());
            if(!material){
                GradientDrawable bBg=shape(card,22);
                if(!dark)bBg.setStroke(Math.max(1,dp(0.5f)),0xFFEBEAE6);
                box.setBackground(bBg);pad(box,14,4,14,4);
            }
            int avTotal=available.size();
            for(int ai=0;ai<avTotal;ai++){
                LangPacks.Pack p=available.get(ai);
                if(ai>0){if(material)gap(box,3);else line(box);}
                boolean activeDl=p.id.equals(downloadingPackId);
                String sz="~"+android.text.format.Formatter.formatShortFileSize(this,p.gzBytes);
                LinearLayout rowWrap=add(box,col());
                if(material){rowWrap.setBackground(segmentedBg(ai,avTotal,card));pad(rowWrap,14,2,10,2);}
                LinearLayout r=add(rowWrap,row());r.setMinimumHeight(dp(58));pad(r,3,8,3,8);
                put(r,icon("globe",20,activeDl?accentText:fg),24,26,0);gap(r,11);
                LinearLayout labels=put(r,col(),0,wrap,1);
                TextView pTitle=add(labels,text(p.label(isEn),15,fg));
                if(material)pTitle.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
                gap(labels,3);
                TextView subView=add(labels,text(activeDl?(downloadPct>=90?tr("Распаковка… ","Unpacking… ")+downloadPct+"%":tr("Загрузка… ","Downloading… ")+downloadPct+"%"):sz+" · "+p.id,12,activeDl?accentText:muted));
                if(activeDl){
                    activeDlLabel=subView;
                    action(r,"close",tr("Отменить загрузку","Cancel download"),()->{cancelDownload=true;});
                    activeDlBar=put(rowWrap,new WavyProgressView(),fill,16,0);
                    activeDlBar.setIndeterminate(downloadPct<=0);
                    activeDlBar.setProgress(downloadPct);
                    gap(rowWrap,6);
                }else{
                    action(r,"import",tr("Скачать ","Download ")+p.label(isEn),()->startPackDownload(p));
                    hit(r,null,()->startPackDownload(p));
                }
            }
        }else if(installed.isEmpty()&&customFiles.isEmpty()){
            add(langPackList,text(tr("Языки не найдены","No languages found"),14,muted));
        }
        gap(langPackList,16);
    }
    private void startPackDownload(LangPacks.Pack pack){
        if(!downloadingPackId.isEmpty()){
            toast(tr("Дождись завершения текущей загрузки","Wait for the current download to finish"));
            return;
        }
        downloadingPackId=pack.id;
        downloadPct=0;
        cancelDownload=false;
        renderLangPacks();
        dlExec.execute(()->{
            try{
                List<String> langs=LangPacks.download(this,pack,pct->{
                    downloadPct=pct;
                    ui.post(()->{
                        if(isDestroyed()||!page.equals("langpacks"))return;
                        if(activeDlBar!=null){
                            activeDlBar.setIndeterminate(pct<=0);
                            activeDlBar.setProgress(pct);
                        }
                        if(activeDlLabel!=null){
                            activeDlLabel.setText(pct>=90
                                    ?tr("Распаковка… ","Unpacking… ")+pct+"%"
                                    :tr("Загрузка… ","Downloading… ")+pct+"%");
                        }
                    });
                },()->cancelDownload);
                ui.post(()->{
                    downloadingPackId="";downloadPct=0;cancelDownload=false;
                    if(isDestroyed())return;
                    toast(tr("Пакет установлен · языков: ","Pack installed · languages: ")+langs.size());
                    if(page.equals("langpacks"))renderLangPacks();
                    else if(page.equals("settings"))settingsScreen();
                });
            }catch(Exception e){
                boolean wasCancelled=cancelDownload;
                ui.post(()->{
                    downloadingPackId="";downloadPct=0;cancelDownload=false;
                    if(isDestroyed())return;
                    toast(wasCancelled?tr("Загрузка отменена","Download cancelled"):RecordingService.reason(e));
                    if(page.equals("langpacks"))renderLangPacks();
                });
            }
        });
    }
    private void importLangPackFile(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                .addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{internalActivityLaunch=true;startActivityForResult(i,PICK_LANG_PACK);}
        catch(ActivityNotFoundException e){internalActivityLaunch=false;toast(tr("На устройстве нет приложения для выбора файлов","No file picker app available"));}
    }
    private LinearLayout settingsGroup(String label){
        TextView lbl;
        if(!material){
            lbl=add(root,mono(label.toUpperCase(Locale.ROOT),11,muted));
            lbl.setLetterSpacing(0.10f);
            pad(lbl,12,2,8,8);
            LinearLayout box=add(root,col());
            GradientDrawable gBg=shape(card,22);
            if(!dark)gBg.setStroke(Math.max(1,dp(0.5f)),0xFFEBEAE6);
            box.setBackground(gBg);
            pad(box,14,2,14,2);
            return box;
        }
        // Material 3 Expressive segmented grouped list (Android 16)
        lbl=add(root,text(label,13,accentText));
        lbl.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        pad(lbl,16,2,8,8);
        return add(root,col());
    }
    private LinearLayout settingsRow(LinearLayout group,int idx,int total,String symbol,String title,String desc,String rightVal,Runnable act){
        if(material){
            if(idx>0)gap(group,3);
            LinearLayout v=item(group,symbol,title,desc,act);
            v.setBackground(segmentedBg(idx,total,card));
            pad(v,16,11,14,11);
            if(rightVal!=null&&!rightVal.isEmpty()){
                gap(v,8);
                TextView rv=text(rightVal,13,muted);single(rv);
                addInline(v,rv);gap(v,6);
            }
            put(v,icon("next",16,muted),20,20,0);
            return v;
        }
        if(idx>0)line(group);
        LinearLayout v=item(group,symbol,title,desc,act);
        if((desc==null||desc.isEmpty())&&v.getChildCount()>=3&&v.getChildAt(2) instanceof LinearLayout){
            LinearLayout lbls=(LinearLayout)v.getChildAt(2);
            if(lbls.getChildCount()>0&&lbls.getChildAt(0) instanceof TextView)single((TextView)lbls.getChildAt(0));
        }
        if(rightVal!=null&&!rightVal.isEmpty()){
            gap(v,8);
            TextView rv=text(rightVal,13,muted);single(rv);
            addInline(v,rv);gap(v,6);
        }
        put(v,icon("next",15,muted),18,18,0);
        return v;
    }
    private LinearLayout settingsToggleRow(LinearLayout group,int idx,int total,String symbol,String title,String desc,boolean on,Runnable act){
        if(material){
            if(idx>0)gap(group,3);
            LinearLayout v=item(group,symbol,title,desc,act);
            v.setBackground(segmentedBg(idx,total,card));
            pad(v,16,11,14,11);
            gap(v,10);
            put(v,togglePill(on),52,30,0);
            return v;
        }
        if(idx>0)line(group);
        LinearLayout v=item(group,symbol,title,desc,act);
        gap(v,10);
        put(v,togglePill(on),46,26,0);
        return v;
    }
    private void animateCardHeight(View cardView,int fromPx,int toPx){
        if(cardView==null||fromPx<=0||toPx<=0||fromPx==toPx)return;
        ViewGroup.LayoutParams lp=cardView.getLayoutParams();
        if(lp==null)return;
        lp.height=fromPx;
        cardView.setLayoutParams(lp);
        android.animation.ValueAnimator va=android.animation.ValueAnimator.ofInt(fromPx,toPx);
        va.setDuration(260);
        va.setInterpolator(EASE);
        va.addUpdateListener(a->{
            ViewGroup.LayoutParams p=cardView.getLayoutParams();
            if(p!=null){p.height=(int)a.getAnimatedValue();cardView.setLayoutParams(p);}
        });
        va.start();
    }
    private View face(boolean isLive){
        int hDp=height();
        boolean compact=hDp<640;
        if(!material){
            // Authentic Nothing OS 3.0 Concept 1 tall borderless matte-graphite cassette card (H / W ~ 1.08–1.10 on every phone!)
            int cardW=Math.max(280,shortSide()-40);
            int targetH=Math.round(cardW*1.09f);
            int maxH=Math.max(250,hDp-320);
            int heroH=Math.min(targetH,maxH);
            LinearLayout face=put(root,col(),fill,heroH,0);
            GradientDrawable fBg=shape(card,30);
            if(!dark)fBg.setStroke(Math.max(1,dp(0.5f)),rule);
            face.setBackground(fBg);
            selectors(face,isLive?null:this::home);
            timer=null;
            spring(face);
            dotTimer=put(face,new DotClockView(),fill,Math.max(40,Math.round(heroH*0.142f)),0);
            dotTimer.setTimeText(isLive?Store.time(recorded):"00:00:00");
            spring(face);
            cassetteReels=put(face,new CassetteReelsView(),fill,Math.max(58,Math.round(heroH*0.195f)),0);
            cassetteReels.setSpinning(isLive&&!paused);
            spring(face);
            meter=put(face,new Signal(isLive?WAVE_LIVE:WAVE_HOME),fill,Math.max(66,Math.round(heroH*0.215f)),0);
            gap(face,Math.max(18,Math.round(heroH*0.068f)));
            if(isLive)meter.showLive();
            return face;
        }
        LinearLayout face=add(root,col());
        face.setBackground(shape(card,30));
        dotTimer=null;cassetteReels=null;
        selectors(face,isLive?null:this::home);
        timer=text(isLive?Store.time(recorded):"00:00:00",Math.min(46,shortSide()*.125f),fg);
        timer.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        timer.setGravity(CENTER);timer.setLetterSpacing(-.03f);timer.setFontFeatureSettings("tnum");timer.setTextScaleX(1);
        timer.setAutoSizeTextTypeUniformWithConfiguration(24,Math.min(46,(int)(shortSide()*.125f)),1,android.util.TypedValue.COMPLEX_UNIT_DIP);
        put(face,timer,fill,compact?50:60,0);
        meter=put(face,new Signal(isLive?WAVE_LIVE:WAVE_HOME),fill,compact?72:96,0);
        gap(face,14);
        if(isLive)meter.showLive();
        return face;
    }
    private void addInline(LinearLayout r,View v){put(r,v,wrap,wrap,0);}
    private void morphIn(View v,float dyDp,float startScale){
        if(v==null)return;
        v.setAlpha(0f);
        if(dyDp!=0f)v.setTranslationY(dp(dyDp));
        if(startScale!=1f){v.setScaleX(startScale);v.setScaleY(startScale);}
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(EASE).start();
    }
    private LinearLayout expressiveDockPill(LinearLayout parent,String symbol,String title,Runnable run){
        LinearLayout p=put(parent,row(),0,50,1);
        p.setGravity(CENTER);
        p.setBackground(shape(tonalBg,25));
        pad(p,10,0,12,0);
        put(p,icon(symbol,18,tonalFg),19,19,0);
        gap(p,7);
        TextView lbl=text(title,14,tonalFg);
        lbl.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        single(lbl);
        addInline(p,lbl);
        hit(p,title,run);
        return p;
    }
    private FrameLayout circleAction(LinearLayout parent,String symbol,String desc,Runnable run){
        FrameLayout f=new FrameLayout(this);
        GradientDrawable cBg=shape(tonalBg,29);
        if(!dark)cBg.setStroke(Math.max(1,dp(0.5f)),rule);
        f.setBackground(cBg);
        f.addView(icon(symbol,21,dark?0xFFE4E4E8:fg),new FrameLayout.LayoutParams(fill,fill,CENTER));
        put(parent,f,58,58,0);
        hit(f,desc,run);
        f.setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf(dark?0x30ffffff:0x20000000),null,shape(Color.WHITE,29)));
        return f;
    }
    private void updatePauseDockButton(){
        if(recPauseBtn==null)return;
        recPauseBtn.removeAllViews();
        String desc=paused?tr("Продолжить","Resume"):tr("Пауза","Pause");
        recPauseBtn.setContentDescription(desc);
        if(material){
            LinearLayout p=(LinearLayout)recPauseBtn;
            put(p,icon(paused?"play":"pause",18,tonalFg),19,19,0);
            gap(p,7);
            TextView lbl=text(paused?tr("Дальше","Resume"):tr("Пауза","Pause"),14,tonalFg);
            lbl.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            single(lbl);
            addInline(p,lbl);
        }else{
            recPauseBtn.addView(icon(paused?"play":"pause",21,dark?0xFFE4E4E8:fg),new FrameLayout.LayoutParams(fill,fill,CENTER));
        }
    }
    private void controls(boolean recording,boolean morph){
        gap(root,height()<640?10:16);
        if(!material){
            // Authentic Nothing Concept 1 full-width dock: side 58dp borderless circles aligned FLUSH with card edges!
            LinearLayout bar=put(root,row(),fill,68,0);bar.setGravity(CENTER_VERTICAL);
            dockSlot=bar;
            FrameLayout leftBtn=recording
                    ?circleAction(bar,paused?"play":"pause",paused?tr("Продолжить","Resume"):tr("Пауза","Pause"),()->command(PAUSE))
                    :circleAction(bar,"import",tr("Импорт","Import"),this::importAudio);
            if(recording)recPauseBtn=leftBtn;
            View centerBtn;
            if(recording){
                spring(bar);
                centerBtn=put(bar,hit(recordButton(true),tr("Остановить и сохранить","Stop and save"),()->command(STOP)),66,66,0);
                spring(bar);
            }else{
                gap(bar,14);
                centerBtn=put(bar,hit(recordButton(false),tr("Начать запись","Start recording"),this::begin),0,58,1);
                gap(bar,14);
            }
            FrameLayout rightBtn=recording
                    ?circleAction(bar,"flag",tr("Метка","Mark"),()->command(MARK))
                    :circleAction(bar,"archive_box",tr("Архив","Archive"),()->{query=filter=subFilter="";selectMode=false;selectedIds.clear();archive(ANIM_FORWARD);});
            if(morph){
                if(leftBtn.getChildCount()>0)morphIn(leftBtn.getChildAt(0),0f,0.82f);
                if(rightBtn.getChildCount()>0)morphIn(rightBtn.getChildAt(0),0f,0.82f);
                morphIn(centerBtn,0f,0.90f);
            }
            return;
        }
        // Google Android 16 Material 3 Expressive unified floating pill dock: locked coordinates across Home <-> Recording!
        LinearLayout dock=add(root,row());
        dockSlot=dock;
        dock.setGravity(CENTER);
        dock.setBackground(shape(card,32));
        pad(dock,7,7,7,7);
        LinearLayout leftPill=recording
                ?expressiveDockPill(dock,paused?"play":"pause",paused?tr("Дальше","Resume"):tr("Пауза","Pause"),()->command(PAUSE))
                :expressiveDockPill(dock,"import",tr("Импорт","Import"),this::importAudio);
        if(recording)recPauseBtn=leftPill;
        gap(dock,8);
        View centerBtn=put(dock,hit(recordButton(recording),recording?tr("Остановить и сохранить","Stop and save"):tr("Начать запись","Start recording"),()->{
            if(recording)command(STOP);else begin();
        }),88,50,0);
        gap(dock,8);
        LinearLayout rightPill=recording
                ?expressiveDockPill(dock,"mark",tr("Метка","Mark"),()->command(MARK))
                :expressiveDockPill(dock,"folder",tr("Архив","Archive"),()->{query=filter=subFilter="";selectMode=false;selectedIds.clear();archive(ANIM_FORWARD);});
        if(morph){
            morphIn(leftPill,0f,0.94f);
            morphIn(rightPill,0f,0.94f);
            morphIn(centerBtn,0f,0.90f);
        }
    }
    private void home(){home(ANIM_NONE);}
    private void home(int anim){
        boolean morph=anim==ANIM_MORPH;
        startPage("home",anim);index();fromArchive=false;selectMode=false;selectedIds.clear();
        LinearLayout h=head(null,null);
        View gearBtn;
        if(!material){
            gearBtn=put(h,icon("gear",21,dark?0xFFE4E4E8:fg),46,46,0);
            GradientDrawable gBg=shape(tonalBg,23);
            if(!dark)gBg.setStroke(Math.max(1,dp(0.5f)),rule);
            gearBtn.setBackground(gBg);
            hit(gearBtn,tr("Настройки","Settings"),()->settingsScreen(ANIM_FORWARD));
        }else{
            gearBtn=put(h,icon("gear",20,tonalFg),40,40,0);
            gearBtn.setBackground(shape(tonalBg,20));
            hit(gearBtn,tr("Настройки","Settings"),()->settingsScreen(ANIM_FORWARD));
        }
        if(jobBanner!=null&&jobBanner.getVisibility()==View.VISIBLE)gap(root,10);
        int prevCardPx=lastNothingCardPx;
        View heroCard=face(false);
        if(!material&&heroCard.getLayoutParams()!=null){
            int targetPx=heroCard.getLayoutParams().height;
            lastNothingCardPx=targetPx;
            if(morph&&prevCardPx>0&&prevCardPx!=targetPx){
                animateCardHeight(heroCard,prevCardPx,targetPx);
                if(dotTimer!=null)morphIn(dotTimer,0f,0.92f);
                if(cassetteReels!=null)morphIn(cassetteReels,0f,0.92f);
            }
        }
        gap(root,16);
        LinearLayout bodySlot=put(root,col(),fill,0,1);
        heading(bodySlot,material?tr("Последние записи","Recent recordings"):tr("Недавние","Recent"));
        int recCount=Math.min(2,ids.size());
        for(int i=0;i<recCount;i++)fileRow(bodySlot,ids.get(i),i,recCount,false);
        if(ids.isEmpty()){
            TextView t=text(tr("Начни запись или импортируй аудио.","Start recording or import audio."),14,muted);
            t.setGravity(CENTER);put(bodySlot,t,fill,75,0);
        }
        controls(false,morph);
        if(morph){
            morphIn(gearBtn,0f,0.86f);
            morphIn(bodySlot,8f,1f);
        }
    }
    private void fileRow(LinearLayout box,String id,int idx,int total,boolean inArchive){
        if(idx>0)gap(box,material?3:10);
        JSONObject m=entries.get(id);
        boolean hasAudio=playableIds.contains(id);
        boolean hasText=PublicStore.hasText(this,id);
        String shownTitle=name(m);
        boolean swipeable=!(inArchive&&selectMode);
        int rowH=(!material&&!inArchive)?56:64;
        LinearLayout r=swipeable?row():put(box,row(),fill,rowH,0);
        pad(r,(!material&&!inArchive)?20:14,0,18,0);
        if(!swipeable){
            if(material){
                r.setBackground(segmentedBg(idx,total,card));
            }else{
                GradientDrawable selBg=shape(card,28);
                if(!dark)selBg.setStroke(Math.max(1,dp(0.5f)),rule);
                r.setBackground(selBg);
            }
        }
        if(inArchive&&selectMode){
            boolean checked=selectedIds.contains(id);
            View check=put(r,icon(checked?"check":"plus",18,checked?(material?onPrimary:bg):muted),38,38,0);
            check.setBackground(shape(checked?(material?primary:accent):dim,30));
            if(!checked)check.setAlpha(0.45f);
            gap(r,12);
        }else if(material||inArchive){
            if(hasAudio){
                View play=put(r,icon("play",16,material?tonalFg:fg),38,38,0);
                play.setBackground(shape(material?tonalBg:dim,material?11:19));
                hit(play,tr("Слушать ","Play ")+shownTitle,()->{Haptics.tick(this);detail(id,true,ANIM_FORWARD);});gap(r,12);
            }else{
                View doc=put(r,icon("text",16,muted),38,38,0);
                doc.setBackground(shape(dim,material?11:19));
                gap(r,12);
            }
        }
        LinearLayout middle=put(r,col(),0,wrap,1);
        TextView titleTv=add(middle,text(shownTitle,15,(!material&&dark)?0xFFE4E4E8:fg));single(titleTv);
        if(material)titleTv.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        if(material||inArchive){
            gap(middle,3);
            String sub=subtitleLine(m,shownTitle);
            if(!hasAudio)sub+=m.optBoolean("audioDeleted",false)?tr(" · только текст"," · text only"):tr(" · аудио недоступно"," · audio unavailable");
            else if(!hasText)sub+=tr(" · без текста"," · no transcript");
            single(add(middle,text(sub,12,muted)));
        }else if(!hasAudio||!hasText){
            gap(middle,2);
            String tag=!hasAudio?tr("только текст","text only"):tr("без текста","no transcript");
            single(add(middle,text(tag,11,muted)));
        }
        gap(r,8);
        String durTxt=hasAudio?shortTime(PublicStore.durationMs(this,id,m)):(hasText?"TXT":"—");
        addInline(r,material?tnum(durTxt,13,muted):mono(durTxt,13.5f,dark?0xFF909096:muted));
        if(!material&&swipeable){
            gap(r,8);
            put(r,icon("next",15,dark?0xFFA8A8AE:muted),16,16,0);
        }
        if(inArchive&&selectMode){
            hit(r,null,()->{
                Haptics.tick(this);
                if(!selectedIds.remove(id))selectedIds.add(id);
                archive();
            });
        }else{
            hit(r,null,()->{Haptics.tick(this);detail(id,false,ANIM_FORWARD);});
            if(inArchive){
                r.setOnLongClickListener(v->{
                    Haptics.click(this);
                    selectMode=true;selectedIds.clear();selectedIds.add(id);archive();return true;
                });
            }
            SwipeRow sr=new SwipeRow(r,true,idx,total,
                    ()->moveRecordSheet(id,()->{
                        if(page.equals("archive"))archive();
                        else if(page.equals("home"))home();
                    }),
                    ()->scheduleDeleteRecording(id,false));
            put(box,sr,fill,rowH,0);
        }
    }
    private void scheduleDeleteRecording(String id,boolean fromDetail){
        if(id==null||id.isEmpty())return;
        commitPendingActionBar();
        pendingDeletes.add(id);
        selectedIds.remove(id);
        if(fromDetail){
            release();
            backDetail();
        }else if(page.equals("archive")){
            archive();
        }else if(page.equals("home")){
            home();
        }
        showActionBar(
                tr("Запись удалена","Recording deleted"),
                tr("Отменить","Undo"),
                5000,
                ()->{
                    pendingDeletes.remove(id);
                    if(page.equals("archive"))archive();
                    else if(page.equals("home"))home();
                },
                ()->io.execute(()->{
                    try{Materials.delete(this,id);}catch(Exception ignored){}
                    ui.post(()->pendingDeletes.remove(id));
                })
        );
    }
    private void archive(){archive(ANIM_NONE);}
    private void archive(int anim){
        startPage("archive",anim);index();fromArchive=true;
        selectedIds.retainAll(ids);
        LinearLayout h=head(selectMode?tr("Выбрано: ","Selected: ")+selectedIds.size():tr("Архив","Archive"),()->{
            if(selectMode){selectMode=false;selectedIds.clear();archive();}else home(ANIM_BACK);
        });
        if(selectMode){
            action(h,"share",tr("Полный архив","Full archive"),()->{
                if(selectedIds.isEmpty())toast(tr("Сначала выбери записи","Select recordings first"));
                else bulkZipOptions(new ArrayList<>(selectedIds));
            });
            action(h,"more",tr("Действия с выбранными","Bulk actions"),this::bulkActionsSheet);
            action(h,"close",tr("Отменить выбор","Cancel selection"),()->{selectMode=false;selectedIds.clear();archive();});
        }else{
            if(material){
                View pl=put(h,icon("plus",20,tonalFg),40,40,0);pl.setBackground(shape(tonalBg,20));
                hit(pl,tr("Новая тема","New topic"),()->addSubjectSheet(this::archive));
                gap(h,8);
                View im=put(h,icon("import",19,tonalFg),40,40,0);im.setBackground(shape(tonalBg,20));
                hit(im,tr("Импорт","Import"),this::importAudio);
            }else{
                action(h,"plus",tr("Новая тема","New topic"),()->addSubjectSheet(this::archive));
                action(h,"import",tr("Импорт","Import"),this::importAudio);
            }
        }
        EditText input=field(root,tr("Поиск по тексту и названию","Search transcripts and titles"),query,false);
        GradientDrawable iBg=shape(card,24);if(!material)iBg.setStroke(Math.max(1,dp(0.8f)),rule);
        input.setBackground(iBg);input.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        gap(root,12);
        HashMap<String,Integer> counts=new HashMap<>();
        for(JSONObject m:entries.values()){
            String c=Subjects.normalizeCourseName(m.optString("course",""));
            counts.put(c,counts.getOrDefault(c,0)+1);
        }
        HorizontalScrollView chipsScroll=new HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chips=row();
        chipsScroll.addView(chips);
        add(root,chipsScroll);
        folderChip(chips,tr("Все","All"),ids.size(),filter.isEmpty(),()->{filter="";subFilter="";archive();});
        Map<String,Subjects.Item> topics=new HashMap<>();
        for(Subjects.Item subject:Subjects.load(prefs))topics.put(subject.name,subject);
        for(String folder:Subjects.archiveFilters(prefs,entries.values())){
            int c=counts.getOrDefault(folder,0);
            View chip=folderChip(chips,L10n.topic(isEn,folder),c,folder.equals(filter),()->{filter=folder;subFilter="";archive();});
            if(!selectMode&&topics.containsKey(folder))topicHold(chip,topics.get(folder),this::archive);
        }
        if(!filter.isEmpty()){
            LinkedHashMap<String,Integer> subCounts=new LinkedHashMap<>();
            int topicTotal=0;
            for(JSONObject m:entries.values()){
                if(!filter.equals(Subjects.normalizeCourseName(m.optString("course",""))))continue;
                topicTotal++;
                String st=m.optString("subtopic","").trim();
                if(!st.isEmpty())subCounts.put(st,subCounts.getOrDefault(st,0)+1);
            }
            if(!subCounts.isEmpty()){
                gap(root,8);
                ArrayList<String> subKeys=new ArrayList<>(subCounts.keySet());
                subKeys.sort((a,b)->{
                    if(CallSync.UNKNOWN_SUBTOPIC.equals(a))return -1;
                    if(CallSync.UNKNOWN_SUBTOPIC.equals(b))return 1;
                    int cmp=Integer.compare(subCounts.get(b),subCounts.get(a));
                    return cmp!=0?cmp:a.compareToIgnoreCase(b);
                });
                if(!subFilter.isEmpty()&&!subCounts.containsKey(subFilter))subFilter="";
                HorizontalScrollView subScroll=new HorizontalScrollView(this);
                subScroll.setHorizontalScrollBarEnabled(false);
                LinearLayout subChips=row();
                subScroll.addView(subChips);
                add(root,subScroll);
                folderChip(subChips,tr("Все","All"),topicTotal,subFilter.isEmpty(),()->{subFilter="";archive();});
                for(String st:subKeys){
                    folderChip(subChips,L10n.topic(isEn,st),subCounts.get(st),st.equals(subFilter),()->{subFilter=st;archive();});
                }
            }else subFilter="";
        }
        if(selectMode){
            gap(root,10);
            LinearLayout bar=add(root,row());
            boolean allSel=!visibleIds.isEmpty()&&selectedIds.containsAll(visibleIds);
            LinearLayout selBtn=put(bar,row(),0,40,1);selBtn.setGravity(CENTER);selBtn.setBackground(shape(card,20));
            addInline(selBtn,text(allSel?tr("Снять выбор","Clear"):tr("Выбрать все","Select all"),13,fg));
            hit(selBtn,tr("Выбрать все","Select all"),()->{
                if(allSel)selectedIds.removeAll(visibleIds);
                else selectedIds.addAll(visibleIds);
                archive();
            });
            gap(bar,8);
            LinearLayout actBtn=put(bar,row(),0,40,1);actBtn.setGravity(CENTER);
            actBtn.setBackground(shape(selectedIds.isEmpty()?card:(material?primary:fg),20));
            addInline(actBtn,text(tr("Действия (","Actions (")+selectedIds.size()+")",13,selectedIds.isEmpty()?muted:(material?onPrimary:bg)));
            hit(actBtn,tr("Действия с выбранными","Bulk actions"),this::bulkActionsSheet);
        }
        gap(root,10);
        results=add(root,col());showFiles();
        input.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){query=s.toString();showFiles();}
        });
    }
    private void bulkActionsSheet(){
        if(selectedIds.isEmpty()){toast(tr("Сначала выбери записи","Select recordings first"));return;}
        ArrayList<String> targetIds=new ArrayList<>(selectedIds);
        int canDropAudio=0, canDropText=0;
        long audioBytesFreed=0;
        for(String id:targetIds){
            JSONObject m=entries.get(id);
            boolean ha=m!=null&&!m.optBoolean("audioDeleted",false)&&PublicStore.hasAudio(this,id,m);
            boolean ht=PublicStore.hasText(this,id);
            if(ha&&ht){canDropAudio++;audioBytesFreed+=PublicStore.audioSize(this,id,m);canDropText++;}
        }
        final int dropAudio=canDropAudio, dropText=canDropText;
        LinearLayout b=bottom(tr("Выбрано записей: ","Selected: ")+targetIds.size());
        option(b,"share",tr("Полный архив (ZIP)","Full archive (ZIP)"),tr("Экспорт "+targetIds.size()+" зап. с текстами и материалами","Export "+targetIds.size()+" recordings with transcripts & materials"),
                ()->bulkZipOptions(targetIds));
        if(dropAudio>0){
            String sizeStr=android.text.format.Formatter.formatShortFileSize(this,audioBytesFreed);
            option(b,"voice",tr("Удалить только аудио (оставить текст)","Delete audio only (keep text)"),tr("Записей с текстом: "+dropAudio+" · освободит ~"+sizeStr,"With transcript: "+dropAudio+" · frees ~"+sizeStr),
                    ()->confirm(tr("Удалить аудио в "+dropAudio+" зап. и оставить расшифровки? Освободится ~"+sizeStr+".",
                            "Delete audio for "+dropAudio+" recordings and keep transcripts? Frees ~"+sizeStr+"."),()->{
                        runBulk(tr("Удаляю аудио","Deleting audio"),targetIds,id->Materials.deleteAudioOnly(this,id),tr("Удалено аудио: ","Audio deleted: "));
                    }));
        }else{
            item(b,"voice",tr("Удалить только аудио","Delete audio only"),tr("У выбранных записей нет готовой расшифровки","Selected items have no transcript"),null);
        }
        if(dropText>0){
            option(b,"text",tr("Удалить только расшифровки (оставить аудио)","Delete transcripts only (keep audio)"),tr("Записей с аудио: ","With audio: ")+dropText,
                    ()->confirm(tr("Удалить расшифровки в "+dropText+" зап.? Аудиозаписи сохранятся.","Delete transcripts for "+dropText+" recordings? Audio will remain."),()->{
                        runBulk(tr("Удаляю расшифровки","Deleting transcripts"),targetIds,id->Materials.deleteTranscriptOnly(this,id),tr("Удалено расшифровок: ","Transcripts deleted: "));
                    }));
        }else{
            item(b,"text",tr("Удалить только расшифровки","Delete transcripts only"),tr("У выбранных записей нет аудио или текста","Selected items lack audio or transcript"),null);
        }
        option(b,"layers",tr("Перенести в другую тему","Move to another topic"),tr("Переложить выбранные (","Move selected (")+targetIds.size()+")",()->bulkMoveSheet(targetIds));
        option(b,"trash",tr("Удалить выбранные целиком","Delete selected completely"),tr("Аудио, расшифровки и материалы (","Audio, transcripts & materials (")+targetIds.size()+")",
                ()->confirm(tr("Удалить выбранные записи ("+targetIds.size()+") полностью вместе с аудио и текстами?",
                        "Permanently delete "+targetIds.size()+" selected recordings with audio & transcripts?"),()->{
                    runBulk(tr("Удаляю записи","Deleting recordings"),targetIds,id->{Materials.delete(this,id);return true;},tr("Удалено записей: ","Deleted: "));
                }));
    }
    private void bulkZipOptions(List<String> targetIds){
        if(targetIds==null||targetIds.isEmpty()){toast(tr("Сначала выбери записи","Select recordings first"));return;}
        int matsCount=0, audioCount=0, textCount=0;
        long audioBytes=0;
        for(String id:targetIds){
            JSONObject m=Store.metadata(this,id);
            matsCount+=Materials.list(this,id).length;
            if(PublicStore.hasText(this,id))textCount++;
            if(PublicStore.hasAudio(this,id,m)){
                audioCount++;
                audioBytes+=PublicStore.audioSize(this,id,m);
            }
        }
        LinearLayout b=bottom(tr("Полный архив · "+targetIds.size()+" зап.","Full archive · "+targetIds.size()));
        add(b,text(tr("Расшифровки, таймкоды, фото и материалы в одном ZIP-архиве.\nС текстом: "+textCount+" из "+targetIds.size()+" · прикреплённых файлов: "+matsCount,
                "Transcripts, timestamps, photos, and materials in one ZIP archive.\nWith text: "+textCount+" of "+targetIds.size()+" · attached files: "+matsCount),15,fg));
        gap(b,13);
        CheckBox audio=new CheckBox(b.getContext());audio.setTextColor(fg);audio.setTextSize(15);
        audio.setButtonTintList(android.content.res.ColorStateList.valueOf(accent));
        final boolean canAudio=audioCount>0;
        if(canAudio){
            audio.setText(tr(" Включить аудио ("+audioCount+" зап.) · "," Include audio ("+audioCount+") · ")+android.text.format.Formatter.formatShortFileSize(this,audioBytes));
            audio.setChecked(textCount==0);put(b,audio,fill,48,0);gap(b,12);
        }else{
            audio.setChecked(false);
        }
        pill(b,tr("Поделиться ZIP","Share ZIP"),()->exportMany(targetIds,canAudio&&audio.isChecked(),true));
        option(b,"import",tr("Сохранить ZIP на телефон","Save ZIP to device"),null,()->exportMany(targetIds,canAudio&&audio.isChecked(),false));
    }
    private void exportMany(List<String> targetIds,boolean includeAudio,boolean send){
        process(tr("Собираю архив","Building archive"),()->Materials.exportMany(this,targetIds,includeAudio),f->{
            if(send)share(f);else save(f);
        });
    }
    private interface BulkOp{boolean apply(String id)throws Exception;}
    private void runBulk(String label,List<String> targetIds,BulkOp op,String donePrefix){
        int[] done={0};
        process(label,()->{
            for(String id:targetIds){
                try{if(op.apply(id))done[0]++;}catch(Exception ignored){}
            }
            return null;
        },f->{
            selectMode=false;selectedIds.clear();
            archive();
            toast(donePrefix+done[0]);
        });
    }
    private void bulkMoveSheet(List<String> targetIds){
        LinearLayout b=bottom(tr("Перенести в тему","Move to topic"));
        for(Subjects.Item item:Subjects.load(prefs)){
            String shown=L10n.topic(isEn,item.name);
            option(b,"layers",shown,"",()->runBulk(tr("Переношу записи","Moving recordings"),targetIds,id->{
                JSONObject m=Store.metadata(this,id);
                m.put("course",item.name);
                if(!Subjects.CALLS_NAME.equals(item.name))m.remove("subtopic");
                Store.save(this,id,m);
                PublicStore.syncMeta(this,id,m);
                return true;
            },tr("Перенесено в «"+shown+"»: ","Moved to \""+shown+"\": ")));
        }
    }
    private View folderChip(LinearLayout bar,String label,int count,boolean active,Runnable act){
        LinearLayout chip=row();chip.setGravity(CENTER);
        if(material){
            GradientDrawable bgD=shape(active?tonalBg:bg,12);
            if(!active)bgD.setStroke(Math.max(1,dp(1)),rule);
            chip.setBackground(bgD);
            pad(chip,active?10:13,7,13,7);
            if(active){put(chip,icon("check",14,tonalFg),15,15,0);gap(chip,5);}
            TextView t=text(count>0?label+" · "+count:label,13,active?tonalFg:fg);
            t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));single(t);
            addInline(chip,t);
        }else{
            GradientDrawable bgD=shape(active?fg:card,22);
            if(!active)bgD.setStroke(Math.max(1,dp(0.8f)),rule);
            chip.setBackground(bgD);
            pad(chip,13,8,13,8);
            TextView t=text(count>0?label+" · "+count:label,13,active?bg:fg);single(t);
            addInline(chip,t);
        }
        hit(chip,label,act);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(wrap,dp(36));
        lp.setMarginEnd(dp(8));
        bar.addView(chip,lp);
        return chip;
    }
    private void showFiles(){
        results.removeAllViews();int token=++generation;
        ArrayList<String> idsCopy=new ArrayList<>(ids);
        HashMap<String,JSONObject> metadata=new HashMap<>(entries);
        String f=filter, sf=subFilter, q=query.toLowerCase(Locale.ROOT).trim();
        io.execute(()->{
            List<String> hits=new ArrayList<>();
            for(String id:idsCopy){
                JSONObject m=metadata.get(id);
                String c=Subjects.normalizeCourseName(m.optString("course",""));
                String st=m.optString("subtopic","").trim();
                if(!f.isEmpty()&&!c.equals(f))continue;
                if(!sf.isEmpty()&&!st.equals(sf))continue;
                if(q.isEmpty()||(name(m)+" "+c+" "+st).toLowerCase(Locale.ROOT).contains(q)
                    ||Store.text(Store.file(this,id,".segments")).toLowerCase(Locale.ROOT).contains(q))hits.add(id);
            }
            ui.post(()->{if(generation!=token||isDestroyed())return;
                visibleIds.clear();visibleIds.addAll(hits);
                int n=hits.size();
                for(int i=0;i<n;i++)fileRow(results,hits.get(i),i,n,true);
                if(hits.isEmpty())add(results,text(tr("Записей не найдено","No recordings found"),14,muted));
            });
        });
    }

    private boolean lastPause;
    private void running(){running(ANIM_NONE);}
    private void running(int anim){
        boolean morph=anim==ANIM_MORPH;
        startPage("run",anim);shown=RECORDING;lastPause=paused;
        LinearLayout h=head(null,null);
        View topRightSlot;
        if(!material){
            // Authentic Nothing OS 3.0 Concept 1 right screen:
            // Top-right glowing red dot + crisp monospace REC 00:00, and the Cassette Hero Card smoothly morphs in-place
            // into the focused borderless matte-graphite live dot-matrix waveform card + large live transcript + PHOTO pill!
            LinearLayout recHdr=row();recHdr.setGravity(CENTER_VERTICAL);
            FrameLayout dotWrap=new FrameLayout(this);
            recDotHalo=new View(this);
            recDotHalo.setBackground(shape(0x4AD71921,8));
            recDotHalo.setVisibility(paused?View.INVISIBLE:View.VISIBLE);
            dotWrap.addView(recDotHalo,new FrameLayout.LayoutParams(dp(16),dp(16),CENTER));
            recDotCore=new View(this);
            recDotCore.setBackground(shape(paused?muted:accent,4));
            dotWrap.addView(recDotCore,new FrameLayout.LayoutParams(dp(8),dp(8),CENTER));
            put(recHdr,dotWrap,16,16,0);
            gap(recHdr,8);
            state=mono((paused?tr("ПАУЗА ","PAUSE "):"REC ")+shortTime(recorded),13f,paused?muted:(dark?0xFFEAEAEF:fg));
            state.setLetterSpacing(0.08f);
            addInline(recHdr,state);
            topRightSlot=put(h,recHdr,wrap,46,0);

            int waveH=dp(height()<680?140:172);
            int prevCardPx=lastNothingCardPx;
            lastNothingCardPx=waveH;
            FrameLayout waveCard=new FrameLayout(this);
            GradientDrawable wBg=shape(card,28);
            if(!dark)wBg.setStroke(Math.max(1,dp(0.5f)),rule);
            waveCard.setBackground(wBg);
            meter=new Signal(WAVE_LIVE);
            meter.showLive();
            waveCard.addView(meter,new FrameLayout.LayoutParams(fill,fill));
            note=mono("",11f,dark?0xFFDCDCE0:fg);
            note.setBackground(shape(dim,12));
            note.setLetterSpacing(0.07f);
            pad(note,11,5,11,5);
            note.setVisibility(latestMark.isEmpty()?View.GONE:View.VISIBLE);
            if(!latestMark.isEmpty())note.setText(tr("МЕТКА ","MARK ")+shortMark(latestMark));
            FrameLayout.LayoutParams nlp=new FrameLayout.LayoutParams(wrap,wrap,TOP|END);
            nlp.setMargins(0,dp(14),dp(14),0);
            waveCard.addView(note,nlp);
            root.addView(waveCard,new LinearLayout.LayoutParams(fill,waveH));
            if(morph&&prevCardPx>0&&prevCardPx!=waveH){
                animateCardHeight(waveCard,prevCardPx,waveH);
                morphIn(meter,0f,0.96f);
            }

            LinearLayout bodySlot=put(root,col(),fill,0,1);
            queueNote=add(bodySlot,text("",12,muted));
            pad(queueNote,4,10,4,0);
            int q=pendingCount();
            queueNote.setVisibility(q>0?View.VISIBLE:View.GONE);
            if(q>0)queueNote.setText(tr("В очереди на расшифровку: ","Queued for transcription: ")+q);

            gap(bodySlot,22);
            wordsView=text(preview.isEmpty()?tr("Жду речь…","Listening…"):preview,19f,dark?0xFFEAEAEF:fg);
            wordsView.setLineSpacing(dp(4),1.22f);
            wordsView.setGravity(TOP|Gravity.START);
            wordsView.setMaxLines(8);
            add(bodySlot,wordsView);

            gap(bodySlot,18);
            // Compact borderless matte-graphite PHOTO pill directly beneath live transcript (matches Concept 1 right!)
            LinearLayout pillRow=add(bodySlot,row());
            LinearLayout camBtn=put(pillRow,row(),wrap,40,0);
            camBtn.setGravity(CENTER_VERTICAL);
            GradientDrawable cBg=shape(tonalBg,20);
            if(!dark)cBg.setStroke(Math.max(1,dp(0.5f)),rule);
            camBtn.setBackground(cBg);pad(camBtn,14,0,14,0);
            put(camBtn,icon("camera",16,muted),18,18,0);gap(camBtn,8);
            photoBtnLabel=mono(photoCount>0?tr("ФОТО · ","PHOTO · ")+photoCount:tr("ФОТО","PHOTO"),11.5f,dark?0xFFEAEAEF:fg);
            photoBtnLabel.setLetterSpacing(0.07f);
            addInline(camBtn,photoBtnLabel);
            FrameLayout tw=new FrameLayout(this);
            tw.setOutlineProvider(new ViewOutlineProvider(){
                @Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(7));}
            });
            tw.setClipToOutline(true);
            recPhotoBtnThumb=new ImageView(this);
            recPhotoBtnThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tw.addView(recPhotoBtnThumb,new FrameLayout.LayoutParams(fill,fill));
            LinearLayout.LayoutParams tlp=new LinearLayout.LayoutParams(dp(22),dp(22));
            tlp.setMarginStart(dp(8));
            camBtn.addView(tw,tlp);
            tw.setVisibility(View.GONE);
            recPhotoBtnThumbWrap=tw;
            hit(camBtn,tr("Сделать фото с привязкой ко времени","Take timestamped photo"),this::openCamera);

            recPhotoScroll=new HorizontalScrollView(this);
            recPhotoScroll.setHorizontalScrollBarEnabled(false);
            recPhotoStrip=row();
            recPhotoScroll.addView(recPhotoStrip);
            recPhotoScroll.setVisibility(View.GONE);
            gap(bodySlot,6);
            add(bodySlot,recPhotoScroll);

            controls(true,morph);
            refreshRecordingPhotos();
            if(morph){
                morphIn(topRightSlot,0f,0.88f);
                morphIn(bodySlot,10f,1f);
            }
            return;
        }
        // In-place Home -> Recording morph for Material 3 Expressive:
        // top-right gear becomes "● Идёт запись", hero card stays locked in place,
        // Recent recordings transforms into Transcript + Photo + live text, dock morphs in place!
        state=put(h,text(paused?tr("Ⅱ  Пауза","Ⅱ  Paused"):tr("●  Идёт запись","●  Recording"),13,paused?muted:danger),0,40,2);state.setGravity(END|CENTER_VERTICAL);
        single(state);
        state.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        topRightSlot=state;
        face(true);gap(root,16);
        LinearLayout bodySlot=put(root,col(),fill,0,1);
        queueNote=add(bodySlot,text("",12,muted));
        pad(queueNote,4,0,4,8);
        int q=pendingCount();
        queueNote.setVisibility(q>0?View.VISIBLE:View.GONE);
        if(q>0)queueNote.setText(tr("В очереди на расшифровку: ","Queued for transcription: ")+q);
        LinearLayout trHead=put(bodySlot,row(),fill,40,0);
        TextView tH=put(trHead,text(tr("Расшифровка","Transcript"),15,muted),0,wrap,1);
        tH.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        LinearLayout camBtn=put(trHead,row(),wrap,36,0);
        camBtn.setGravity(CENTER);
        camBtn.setBackground(shape(tonalBg,18));pad(camBtn,13,0,14,0);
        put(camBtn,icon("camera",17,tonalFg),18,18,0);gap(camBtn,6);
        photoBtnLabel=text(photoCount>0?tr("Фото · ","Photo · ")+photoCount:tr("Фото","Photo"),13,tonalFg);
        photoBtnLabel.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        addInline(camBtn,photoBtnLabel);
        hit(camBtn,tr("Сделать фото с привязкой ко времени","Take timestamped photo"),this::openCamera);
        recPhotoScroll=new HorizontalScrollView(this);
        recPhotoScroll.setHorizontalScrollBarEnabled(false);
        recPhotoStrip=row();
        recPhotoScroll.addView(recPhotoStrip);
        recPhotoScroll.setVisibility(View.GONE);
        add(bodySlot,recPhotoScroll);
        note=tnum("",12,tonalFg);
        note.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        note.setBackground(shape(tonalBg,11));
        pad(note,10,4,10,4);
        put(bodySlot,note,wrap,wrap,0);
        note.setVisibility(latestMark.isEmpty()?View.GONE:View.VISIBLE);
        if(!latestMark.isEmpty())note.setText(tr("Метка · ","Mark · ")+shortMark(latestMark));
        gap(bodySlot,10);
        wordsView=text(preview.isEmpty()?tr("Жду речь…","Listening…"):preview,16.5f,fg);
        wordsView.setLineSpacing(dp(3),1.16f);
        wordsView.setGravity(TOP|Gravity.START);
        put(bodySlot,wordsView,fill,0,1);
        controls(true,morph);
        refreshRecordingPhotos();
        if(morph){
            morphIn(topRightSlot,0f,0.90f);
            morphIn(bodySlot,8f,1f);
        }
    }
    private void refreshRecordingPhotos(){
        if(!isRecording())return;
        String id=recordingId;
        if(id==null||id.isEmpty())return;
        int token=generation;
        io.execute(()->{
            List<Materials.PhotoItem> list=Materials.photos(this,id);
            syncPhotoCount(this,id);
            Bitmap latestThumb=list.isEmpty()?null:decodeThumb(list.get(list.size()-1).file,dp(72));
            ui.post(()->{
                if(isDestroyed()||!isRecording())return;
                if(photoBtnLabel!=null){
                    if(!material)photoBtnLabel.setText(list.isEmpty()?tr("ФОТО","PHOTO"):tr("ФОТО · ","PHOTO · ")+list.size());
                    else photoBtnLabel.setText(list.isEmpty()?tr("Фото","Photo"):tr("Фото · ","Photo · ")+list.size());
                }
                if(recPhotoBtnThumbWrap!=null&&recPhotoBtnThumb!=null){
                    if(latestThumb!=null&&!list.isEmpty()){
                        recPhotoBtnThumb.setImageBitmap(latestThumb);
                        recPhotoBtnThumbWrap.setVisibility(View.VISIBLE);
                    }else{
                        recPhotoBtnThumbWrap.setVisibility(View.GONE);
                    }
                }
                updateCameraPhotoPill(list,latestThumb);
                if(recPhotoScroll==null||recPhotoStrip==null||generation!=token)return;
                recPhotoStrip.removeAllViews();
                if(list.isEmpty()){
                    recPhotoScroll.setVisibility(View.GONE);
                    return;
                }
                recPhotoScroll.setVisibility(View.VISIBLE);
                pad(recPhotoStrip,0,6,0,6);
                for(Materials.PhotoItem ph:list){
                    FrameLayout box=new FrameLayout(this);
                    box.setBackgroundColor(card);
                    box.setOutlineProvider(new ViewOutlineProvider(){
                        @Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(14));}
                    });
                    box.setClipToOutline(true);
                    ImageView iv=new ImageView(this);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    box.addView(iv,new FrameLayout.LayoutParams(fill,fill));
                    TextView stamp=mono(shortTime(ph.atMs),10,Color.WHITE);
                    stamp.setBackground(shape(0xB3000000,8));
                    pad(stamp,5,2,5,2);
                    FrameLayout.LayoutParams tlp=new FrameLayout.LayoutParams(wrap,wrap,BOTTOM|Gravity.START);
                    tlp.setMargins(dp(4),0,0,dp(4));
                    box.addView(stamp,tlp);
                    LinearLayout del=row();del.setGravity(CENTER);
                    del.setBackground(shape(0xC8000000,11));
                    put(del,icon("close",12,Color.WHITE),14,14,0);
                    hit(del,tr("Удалить фото ","Delete photo ")+shortTime(ph.atMs),()->deleteRecordingPhoto(id,ph));
                    FrameLayout.LayoutParams dlp=new FrameLayout.LayoutParams(dp(22),dp(22),TOP|END);
                    dlp.setMargins(0,dp(4),dp(4),0);
                    box.addView(del,dlp);
                    hit(box,tr("Фото ","Photo ")+shortTime(ph.atMs),()->recordingPhotosSheet(id));
                    LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(dp(64),dp(64));
                    clp.setMarginEnd(dp(8));
                    recPhotoStrip.addView(box,clp);
                    io.execute(()->{
                        Bitmap bmp=decodeThumb(ph.file,dp(96));
                        if(bmp!=null)ui.post(()->{if(generation==token&&!isDestroyed())iv.setImageBitmap(bmp);});
                    });
                }
            });
        });
    }
    private void updateCameraPhotoPill(List<Materials.PhotoItem> list,Bitmap latestThumb){
        if(cameraPhotoPill==null||cameraBadge==null)return;
        if(list.isEmpty()){
            cameraPhotoPill.setVisibility(View.GONE);
            return;
        }
        Materials.PhotoItem last=list.get(list.size()-1);
        cameraBadge.setText(shortTime(last.atMs)+" · "+list.size());
        if(cameraThumbView!=null&&latestThumb!=null)cameraThumbView.setImageBitmap(latestThumb);
        cameraPhotoPill.setVisibility(View.VISIBLE);
    }
    private void deleteRecordingPhoto(String id,Materials.PhotoItem ph){
        if(ph==null||ph.file==null)return;
        final String origName=ph.file.getName();
        final long atMs=ph.atMs;
        commitPendingActionBar();
        io.execute(()->{
            File backup=null;
            try{backup=Materials.stashPhotoForUndo(this,id,ph);}catch(Exception ignored){}
            final File stashed=backup;
            if(stashed==null)Materials.deletePhoto(this,id,ph.file);
            syncPhotoCount(this,id);
            ui.post(()->{
                if(isDestroyed())return;
                refreshRecordingPhotos();
                if(stashed!=null){
                    showActionBar(
                            tr("Фото "+shortTime(atMs)+" удалено","Photo "+shortTime(atMs)+" deleted"),
                            tr("Отменить","Undo"),
                            5000,
                            ()->io.execute(()->{
                                Materials.restorePhoto(this,id,atMs,stashed,origName);
                                syncPhotoCount(this,id);
                                ui.post(()->{if(!isDestroyed())refreshRecordingPhotos();});
                            }),
                            ()->io.execute(stashed::delete)
                    );
                }else{
                    toast(tr("Фото удалено","Photo deleted"));
                }
            });
        });
    }
    private void deleteLatestRecordingPhoto(){
        if(!isRecording())return;
        final String id=recordingId;
        if(id==null||id.isEmpty())return;
        io.execute(()->{
            List<Materials.PhotoItem> list=Materials.photos(this,id);
            if(list.isEmpty())return;
            Materials.PhotoItem last=list.get(list.size()-1);
            ui.post(()->{if(!isDestroyed())deleteRecordingPhoto(id,last);});
        });
    }
    private void recordingPhotosSheet(String id){
        List<Materials.PhotoItem> list=Materials.photos(this,id);
        if(list.isEmpty()){closeSheet();toast(tr("Фотографий пока нет","No photos yet"));return;}
        LinearLayout b=bottom(tr("Фото записи · ","Recording photos · ")+list.size());
        int token=generation;
        for(Materials.PhotoItem ph:list){
            LinearLayout r=add(b,row());r.setMinimumHeight(dp(64));pad(r,2,6,2,6);
            FrameLayout thumbBox=new FrameLayout(this);
            thumbBox.setBackgroundColor(bg);
            thumbBox.setOutlineProvider(new ViewOutlineProvider(){
                @Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(12));}
            });
            thumbBox.setClipToOutline(true);
            ImageView iv=new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumbBox.addView(iv,new FrameLayout.LayoutParams(fill,fill));
            put(r,thumbBox,48,48,0);gap(r,12);
            LinearLayout info=put(r,col(),0,wrap,1);
            add(info,text(tr("Фото · ","Photo · ")+shortTime(ph.atMs),15,fg));
            gap(info,2);
            single(add(info,text(ph.file.getName(),12,muted)));
            hit(r,tr("Открыть фото","Open photo"),()->viewFile(ph.file));
            action(r,"trash",tr("Удалить фото ","Delete photo ")+shortTime(ph.atMs),()->{
                closeSheet();
                deleteRecordingPhoto(id,ph);
            });
            io.execute(()->{
                Bitmap bmp=decodeThumb(ph.file,dp(96));
                if(bmp!=null)ui.post(()->{if(generation==token&&!isDestroyed())iv.setImageBitmap(bmp);});
            });
        }
    }
    private void openCamera(){
        if(!isRecording()||cameraOpen||cameraClosing)return;
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            internalActivityLaunch=true;
            requestPermissions(new String[]{Manifest.permission.CAMERA},CAM_PERM);
            return;
        }
        ensureStage();
        cameraOpen=true;
        cameraMenuOpen=false;
        cameraPinching=false;
        cameraOverlay=new FrameLayout(this);
        cameraBackdrop=new View(this);
        cameraBackdrop.setBackgroundColor(0x66000000);
        cameraBackdrop.setOnClickListener(v->closeCameraOverlay(true));
        cameraOverlay.addView(cameraBackdrop,new FrameLayout.LayoutParams(fill,fill));

        int screenH=stage.getHeight()>0?stage.getHeight():getResources().getDisplayMetrics().heightPixels;
        int topKeep=dp(210);
        int panelH=Math.max(dp(350),Math.min((int)(screenH*0.72f),screenH-topKeep));

        final int dragSlop=ViewConfiguration.get(this).getScaledTouchSlop();
        cameraPanel=new LinearLayout(this){
            private float downX,downY;
            private boolean draggingDown,decidedDrag;
            private VelocityTracker vt;
            private void resetTracker(){if(vt!=null){vt.recycle();vt=null;}}
            @Override public boolean onInterceptTouchEvent(MotionEvent e){
                int act=e.getActionMasked();
                if(e.getPointerCount()>1||cameraPinching||act==MotionEvent.ACTION_POINTER_DOWN){
                    draggingDown=false;decidedDrag=true;
                    resetTracker();
                    return false;
                }
                if(act==MotionEvent.ACTION_DOWN){
                    animate().cancel();
                    if(cameraBackdrop!=null)cameraBackdrop.animate().cancel();
                    downX=e.getRawX();downY=e.getRawY();
                    draggingDown=false;decidedDrag=false;
                    resetTracker();
                    return false;
                }
                if(act==MotionEvent.ACTION_MOVE&&!decidedDrag){
                    float dx=e.getRawX()-downX, dy=e.getRawY()-downY;
                    if(dy>dragSlop&&dy>Math.abs(dx)*1.2f){
                        decidedDrag=true;draggingDown=true;
                        if(cameraMenuOpen)toggleCameraMenu();
                        vt=VelocityTracker.obtain();
                        vt.addMovement(e);
                        return true;
                    }else if(Math.abs(dx)>dragSlop||dy<-dragSlop){
                        decidedDrag=true;
                    }
                }
                return false;
            }
            @Override public boolean onTouchEvent(MotionEvent e){
                if(!cameraOpen)return super.onTouchEvent(e);
                int act=e.getActionMasked();
                if(vt==null)vt=VelocityTracker.obtain();
                vt.addMovement(e);
                if(act==MotionEvent.ACTION_DOWN){
                    downX=e.getRawX();downY=e.getRawY();draggingDown=false;decidedDrag=false;
                    return true;
                }
                if(act==MotionEvent.ACTION_MOVE){
                    float dy=e.getRawY()-downY;
                    if(!draggingDown&&dy>dragSlop){
                        draggingDown=true;
                        if(cameraMenuOpen)toggleCameraMenu();
                    }
                    if(draggingDown){
                        float ty=dy>=0?dy:dy*0.14f;
                        setTranslationY(ty);
                        if(cameraBackdrop!=null)cameraBackdrop.setAlpha(Math.max(0f,1f-Math.max(0f,ty)/Math.max(1f,panelH)));
                    }
                    return true;
                }
                if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){
                    float vy=0f;
                    if(vt!=null){vt.computeCurrentVelocity(1000);vy=vt.getYVelocity();resetTracker();}
                    float ty=getTranslationY();
                    draggingDown=false;decidedDrag=false;
                    if(ty>panelH*0.22f||(ty>dp(24)&&vy>850f)){
                        closeCameraOverlay(true);
                    }else{
                        animate().translationY(0f).setDuration(190).setInterpolator(EASE).start();
                        if(cameraBackdrop!=null)cameraBackdrop.animate().alpha(1f).setDuration(190).setInterpolator(EASE).start();
                    }
                    return true;
                }
                return super.onTouchEvent(e);
            }
        };
        cameraPanel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable panelBg=new GradientDrawable();
        panelBg.setColor(0xFF0D0D0F);
        float topR=dp(28);
        panelBg.setCornerRadii(new float[]{topR,topR,topR,topR,0,0,0,0});
        cameraPanel.setBackground(panelBg);
        cameraPanel.setClickable(true);
        cameraPanel.setPadding(0,0,0,dp(14)+insetBottom);

        FrameLayout handleArea=new FrameLayout(this);
        handleArea.setContentDescription(tr("Потяни вниз, чтобы закрыть камеру","Drag down to close camera"));
        View handle=new View(this);
        handle.setBackground(shape(0x55FFFFFF,2));
        FrameLayout.LayoutParams hlp=new FrameLayout.LayoutParams(dp(38),dp(4),CENTER);
        handleArea.addView(handle,hlp);
        cameraPanel.addView(handleArea,new LinearLayout.LayoutParams(fill,dp(24)));

        FrameLayout previewBox=new FrameLayout(this);
        previewBox.setBackgroundColor(0xFF161618);
        previewBox.setOutlineProvider(new ViewOutlineProvider(){
            @Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(24));}
        });
        previewBox.setClipToOutline(true);
        final boolean[] pinchHappened={false};
        ScaleGestureDetector zoomDetector=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScaleBegin(ScaleGestureDetector d){
                if(miniCamera==null||!miniCamera.canZoom())return false;
                cameraPinching=true;
                pinchHappened[0]=true;
                if(cameraMenuOpen)toggleCameraMenu();
                return true;
            }
            @Override public boolean onScale(ScaleGestureDetector d){
                if(miniCamera!=null&&miniCamera.canZoom()){
                    miniCamera.setZoom(miniCamera.zoom()*d.getScaleFactor());
                    updateCameraZoomPill();
                }
                return true;
            }
            @Override public void onScaleEnd(ScaleGestureDetector d){
                cameraPinching=false;
            }
        });
        previewBox.setOnTouchListener((v,e)->{
            int act=e.getActionMasked();
            if(act==MotionEvent.ACTION_DOWN)pinchHappened[0]=false;
            zoomDetector.onTouchEvent(e);
            if(e.getPointerCount()>1){
                cameraPinching=true;
                pinchHappened[0]=true;
                if(previewBox.getParent()!=null)previewBox.getParent().requestDisallowInterceptTouchEvent(true);
            }
            if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){
                cameraPinching=false;
                if(previewBox.getParent()!=null)previewBox.getParent().requestDisallowInterceptTouchEvent(false);
                if(act==MotionEvent.ACTION_UP&&!pinchHappened[0]&&cameraMenuOpen)toggleCameraMenu();
            }
            return true;
        });
        LinearLayout.LayoutParams plp=new LinearLayout.LayoutParams(fill,0,1f);
        plp.setMargins(dp(14),0,dp(14),dp(14));
        cameraPanel.addView(previewBox,plp);

        TextureView tv=new TextureView(this);
        previewBox.addView(tv,new FrameLayout.LayoutParams(fill,fill));

        cameraFlashView=new View(this);
        cameraFlashView.setBackgroundColor(Color.WHITE);
        cameraFlashView.setAlpha(0f);
        previewBox.addView(cameraFlashView,new FrameLayout.LayoutParams(fill,fill));

        cameraPhotoPill=row();
        cameraPhotoPill.setGravity(CENTER_VERTICAL);
        cameraPhotoPill.setBackground(shape(0xBF141416,18));
        pad(cameraPhotoPill,4,4,6,4);
        FrameLayout thumbWrap=new FrameLayout(this);
        thumbWrap.setOutlineProvider(new ViewOutlineProvider(){
            @Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(12));}
        });
        thumbWrap.setClipToOutline(true);
        cameraThumbView=new ImageView(this);
        cameraThumbView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbWrap.addView(cameraThumbView,new FrameLayout.LayoutParams(fill,fill));
        put(cameraPhotoPill,thumbWrap,32,32,0);
        gap(cameraPhotoPill,8);
        cameraBadge=mono("",12,Color.WHITE);
        addInline(cameraPhotoPill,cameraBadge);
        gap(cameraPhotoPill,6);
        LinearLayout delLastBtn=put(cameraPhotoPill,row(),26,26,0);
        delLastBtn.setGravity(CENTER);
        delLastBtn.setBackground(shape(0x55FFFFFF,13));
        put(delLastBtn,icon("close",13,Color.WHITE),15,15,0);
        hit(delLastBtn,tr("Удалить последнее фото","Delete latest photo"),this::deleteLatestRecordingPhoto);
        hit(cameraPhotoPill,tr("Снимки записи","Recording photos"),()->{if(isRecording())recordingPhotosSheet(recordingId);});
        cameraPhotoPill.setVisibility(View.GONE);
        FrameLayout.LayoutParams blp=new FrameLayout.LayoutParams(wrap,wrap,TOP|Gravity.START);
        blp.setMargins(dp(12),dp(12),0,0);
        previewBox.addView(cameraPhotoPill,blp);

        cameraStatusPill=text("",12,Color.WHITE);
        cameraStatusPill.setBackground(shape(0x99000000,14));
        pad(cameraStatusPill,10,5,10,5);
        cameraStatusPill.setVisibility(View.GONE);
        FrameLayout.LayoutParams slp=new FrameLayout.LayoutParams(wrap,wrap,TOP|END);
        slp.setMargins(0,dp(12),dp(12),0);
        previewBox.addView(cameraStatusPill,slp);

        cameraZoomPill=mono("1×",12.5f,Color.WHITE);
        cameraZoomPill.setGravity(CENTER);
        cameraZoomPill.setMinWidth(dp(52));
        cameraZoomPill.setMinHeight(dp(34));
        GradientDrawable zpBg=shape(0xB3141416,17);
        zpBg.setStroke(Math.max(1,dp(0.8f)),0x44FFFFFF);
        cameraZoomPill.setBackground(zpBg);
        pad(cameraZoomPill,14,6,14,6);
        cameraZoomPill.setVisibility(View.GONE);
        hit(cameraZoomPill,tr("Цифровой зум","Digital zoom"),()->{
            if(miniCamera!=null&&miniCamera.canZoom()){
                miniCamera.cycleZoom();
                updateCameraZoomPill();
            }
        });
        FrameLayout.LayoutParams zlp=new FrameLayout.LayoutParams(wrap,wrap,BOTTOM|CENTER_HORIZONTAL);
        zlp.setMargins(0,0,0,dp(12));
        previewBox.addView(cameraZoomPill,zlp);

        LinearLayout bar=row();
        bar.setGravity(CENTER);
        pad(bar,28,0,28,0);
        cameraPanel.addView(bar,new LinearLayout.LayoutParams(fill,dp(80)));

        LinearLayout backBtn=put(bar,row(),48,48,0);
        backBtn.setGravity(CENTER);
        backBtn.setBackground(shape(0xFF222226,24));
        put(backBtn,icon("back",22,Color.WHITE),24,24,0);
        hit(backBtn,tr("Закрыть камеру","Close camera"),()->closeCameraOverlay(true));

        spring(bar);

        FrameLayout shutter=new FrameLayout(this);
        View outerRing=new View(this);
        GradientDrawable outerBg=new GradientDrawable();
        outerBg.setShape(GradientDrawable.OVAL);
        outerBg.setColor(Color.TRANSPARENT);
        outerBg.setStroke(dp(3),Color.WHITE);
        outerRing.setBackground(outerBg);
        shutter.addView(outerRing,new FrameLayout.LayoutParams(fill,fill));
        View innerDot=new View(this);
        GradientDrawable innerBg=new GradientDrawable();
        innerBg.setShape(GradientDrawable.OVAL);
        innerBg.setColor(Color.WHITE);
        innerDot.setBackground(innerBg);
        shutter.addView(innerDot,new FrameLayout.LayoutParams(dp(54),dp(54),CENTER));
        put(bar,shutter,68,68,0);
        cameraShutterBtn=shutter;
        shutter.setContentDescription(tr("Сфотографировать","Take photo"));
        shutter.setClickable(true);shutter.setFocusable(true);
        shutter.setOnClickListener(v->{
            pulseShutter();
            snapPhoto();
        });

        spring(bar);

        cameraOptBtn=put(bar,row(),48,48,0);
        cameraOptBtn.setGravity(CENTER);
        cameraOptBtn.setBackground(shape(0xFF222226,24));
        put(cameraOptBtn,icon("more_vert",22,Color.WHITE),24,24,0);
        hit(cameraOptBtn,tr("Настройки камеры","Camera options"),this::toggleCameraMenu);

        cameraOverlay.addView(cameraPanel,new FrameLayout.LayoutParams(fill,panelH,BOTTOM));

        cameraMenuStack=col();
        cameraMenuStack.setGravity(CENTER_HORIZONTAL);
        cameraMenuStack.setVisibility(View.GONE);
        FrameLayout.LayoutParams mlp=new FrameLayout.LayoutParams(wrap,wrap,BOTTOM|END);
        mlp.setMargins(0,0,dp(28),dp(94)+insetBottom);
        cameraOverlay.addView(cameraMenuStack,mlp);

        overlayHost.addView(cameraOverlay,new FrameLayout.LayoutParams(fill,fill));

        cameraBackdrop.setAlpha(0f);
        cameraPanel.setTranslationY(panelH);
        cameraBackdrop.animate().alpha(1f).setDuration(240).setInterpolator(EASE).start();
        cameraPanel.animate().translationY(0f).setDuration(290).setInterpolator(EASE).start();

        miniCamera=new MiniCamera(this,tv,()->{
            updateCameraStatusPill();
            updateCameraZoomPill();
            if(cameraMenuOpen)rebuildCameraMenuButtons();
        },err->{
            toast(err);
            closeCameraOverlay(true);
        });
        miniCamera.start();
        refreshRecordingPhotos();
    }
    private void toggleCameraMenu(){
        if(!cameraOpen||cameraMenuStack==null||cameraOptBtn==null)return;
        cameraMenuOpen=!cameraMenuOpen;
        cameraOptBtn.removeAllViews();
        put(cameraOptBtn,icon(cameraMenuOpen?"close":"more_vert",22,Color.WHITE),24,24,0);
        cameraOptBtn.setContentDescription(cameraMenuOpen?tr("Скрыть настройки камеры","Hide camera options"):tr("Настройки камеры","Camera options"));
        if(cameraMenuOpen){
            rebuildCameraMenuButtons();
            cameraMenuStack.setVisibility(View.VISIBLE);
            cameraMenuStack.setAlpha(0f);
            cameraMenuStack.setTranslationY(dp(16));
            cameraMenuStack.animate().alpha(1f).translationY(0f).setDuration(170).setInterpolator(EASE).start();
        }else{
            cameraMenuStack.animate().alpha(0f).translationY(dp(14)).setDuration(140).setInterpolator(EASE)
                    .withEndAction(()->{if(cameraMenuStack!=null&&!cameraMenuOpen)cameraMenuStack.setVisibility(View.GONE);}).start();
        }
    }
    private void rebuildCameraMenuButtons(){
        MiniCamera cam=miniCamera;
        if(cameraMenuStack==null||cam==null)return;
        cameraMenuStack.removeAllViews();
        if(cam.hasFlash()){
            boolean torch=cam.isTorchOn();
            addCameraMiniBtn(cameraMenuStack,"torch",torch,"",torch?tr("Выключить фонарик","Turn off torch"):tr("Включить фонарик","Turn on torch"),()->{
                cam.toggleTorch();
                updateCameraStatusPill();
                rebuildCameraMenuButtons();
            });
            gap(cameraMenuStack,10);
            int fm=cam.flashMode();
            String fIcon=fm==MiniCamera.FLASH_OFF?"bolt_off":"bolt";
            String badge=fm==MiniCamera.FLASH_AUTO?(isEn?"A":"А"):"";
            addCameraMiniBtn(cameraMenuStack,fIcon,fm==MiniCamera.FLASH_ON,badge,tr("Вспышка: ","Flash: ")+cam.flashLabel(),()->{
                cam.cycleFlash();
                updateCameraStatusPill();
                rebuildCameraMenuButtons();
            });
            if(cam.canFlip())gap(cameraMenuStack,10);
        }
        if(cam.canFlip()){
            addCameraMiniBtn(cameraMenuStack,"flip",cam.isFront(),"",cam.isFront()?tr("Основная камера","Back camera"):tr("Фронтальная камера","Front camera"),()->{
                cam.toggleFacing();
                updateCameraStatusPill();
                rebuildCameraMenuButtons();
            });
        }
    }
    private void addCameraMiniBtn(LinearLayout parent,String symbol,boolean active,String cornerTag,String desc,Runnable act){
        FrameLayout btn=new FrameLayout(this);
        GradientDrawable bg=shape(active?Color.WHITE:0xCC1C1C20,24);
        if(!active)bg.setStroke(Math.max(1,dp(1)),0x33FFFFFF);
        btn.setBackground(bg);
        View ic=icon(symbol,21,active?0xFF111113:Color.WHITE);
        FrameLayout.LayoutParams ilp=new FrameLayout.LayoutParams(dp(24),dp(24),CENTER);
        btn.addView(ic,ilp);
        if(cornerTag!=null&&!cornerTag.isEmpty()){
            TextView tag=text(cornerTag,9,active?0xFF111113:accentText);
            tag.setTypeface(Typeface.create("sans-serif-medium",Typeface.BOLD));
            FrameLayout.LayoutParams tlp=new FrameLayout.LayoutParams(wrap,wrap,BOTTOM|END);
            tlp.setMargins(0,0,dp(8),dp(6));
            btn.addView(tag,tlp);
        }
        hit(btn,desc,act);
        parent.addView(btn,new LinearLayout.LayoutParams(dp(48),dp(48)));
    }
    private void updateCameraZoomPill(){
        if(cameraZoomPill==null||miniCamera==null)return;
        if(!miniCamera.canZoom()){
            cameraZoomPill.setVisibility(View.GONE);
            return;
        }
        float z=miniCamera.zoom();
        int tenths=Math.round(z*10f);
        String label=(tenths%10==0)?((tenths/10)+"×"):String.format(Locale.US,"%.1f×",tenths/10f);
        cameraZoomPill.setText(label);
        cameraZoomPill.setVisibility(View.VISIBLE);
    }
    private void updateCameraStatusPill(){
        if(cameraStatusPill==null||miniCamera==null)return;
        ArrayList<String> tags=new ArrayList<>();
        if(miniCamera.isFront())tags.add(tr("Фронтальная","Front"));
        if(miniCamera.isTorchOn())tags.add(tr("Фонарик","Torch"));
        else if(miniCamera.flashMode()==MiniCamera.FLASH_ON)tags.add(tr("Вспышка: Вкл","Flash: On"));
        else if(miniCamera.flashMode()==MiniCamera.FLASH_AUTO)tags.add(tr("Вспышка: Авто","Flash: Auto"));
        if(tags.isEmpty()){
            cameraStatusPill.setVisibility(View.GONE);
        }else{
            cameraStatusPill.setText(TextUtils.join(" · ",tags));
            cameraStatusPill.setVisibility(View.VISIBLE);
        }
    }
    private void pulseShutter(){
        View v=cameraShutterBtn;
        if(v==null)return;
        v.animate().cancel();
        v.animate().scaleX(0.90f).scaleY(0.90f).setDuration(75).withEndAction(()->
                v.animate().scaleX(1f).scaleY(1f).setDuration(110).start()).start();
    }
    private void snapPhoto(){
        MiniCamera cam=miniCamera;
        if(cam==null||!cameraOpen||!isRecording())return;
        final String targetId=recordingId;
        final long atMs=recorded;
        if(targetId==null||targetId.isEmpty())return;
        if(cameraFlashView!=null){
            cameraFlashView.animate().cancel();
            cameraFlashView.setAlpha(0.75f);
            cameraFlashView.animate().alpha(0f).setDuration(200).start();
        }
        cam.capture(jpeg->{
            io.execute(()->{
                try{
                    Materials.savePhoto(this,targetId,atMs,jpeg);
                    notePhotoSaved(targetId);
                    ui.post(()->{
                        if(isDestroyed())return;
                        refreshRecordingPhotos();
                    });
                }catch(Exception e){
                    ui.post(()->toast(tr("Не удалось сохранить фото: ","Failed to save photo: ")+RecordingService.reason(e)));
                }
            });
        },this::toast);
    }
    private void closeCameraOverlay(boolean animate){
        if(!cameraOpen&&cameraOverlay==null)return;
        MiniCamera cam=miniCamera;
        miniCamera=null;
        if(cam!=null)cam.close();
        View overlay=cameraOverlay;
        View panel=cameraPanel;
        View backdrop=cameraBackdrop;
        View menu=cameraMenuStack;
        cameraOpen=false;
        cameraMenuOpen=false;
        cameraPinching=false;
        cameraOverlay=null;cameraPanel=null;cameraBackdrop=null;cameraShutterBtn=null;
        cameraFlashView=null;cameraStatusPill=null;cameraBadge=null;cameraZoomPill=null;
        cameraPhotoPill=null;cameraThumbView=null;cameraMenuStack=null;cameraOptBtn=null;
        if(overlay==null)return;
        if(!animate||panel==null||overlayHost==null){
            if(overlayHost!=null)overlayHost.removeView(overlay);
            return;
        }
        cameraClosing=true;
        int h=panel.getHeight()>0?panel.getHeight():dp(420);
        float rem=Math.max(0.25f,Math.min(1f,(h-Math.max(0f,panel.getTranslationY()))/Math.max(1f,h)));
        long dur=Math.round(230*rem);
        if(menu!=null)menu.setVisibility(View.GONE);
        if(backdrop!=null)backdrop.animate().alpha(0f).setDuration(Math.max(110,dur)).setInterpolator(EASE).start();
        panel.animate().translationY(h).setDuration(Math.max(120,dur)).setInterpolator(EASE).withEndAction(()->{
            cameraClosing=false;
            if(overlayHost!=null)overlayHost.removeView(overlay);
        }).start();
    }
    private void begin(){
        if(isRecording()||working){toast(tr("Дождись завершения текущей операции","Wait for the current operation to finish"));return;}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            internalActivityLaunch=true;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MIC);return;
        }
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED
                &&!prefs.getBoolean("asked",false)){
            prefs.edit().putBoolean("asked",true).apply();
            internalActivityLaunch=true;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFY);return;
        }
        Subjects.Item sub=currentSubject();
        String title=Subjects.isSpecial(sub.id)?tr("Запись","Recording"):L10n.topic(isEn,sub.name);
        start(RecordingService.START,title,null);
    }
    public void onRequestPermissionsResult(int code,String[] p,int[] result){
        super.onRequestPermissionsResult(code,p,result);
        if(code==CAM_PERM){
            if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED){
                if(isRecording())openCamera();
            }else toast(tr("Для съёмки разреши доступ к камере в настройках Umarell.","Allow camera access in Umarell settings."));
            return;
        }
        if(code==MIC&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            toast(tr("Для записи разреши доступ к микрофону в настройках Umarell.","Allow microphone access in Umarell settings."));return;
        }
        if(code==MIC||code==NOTIFY)begin();
    }
    private void command(String action){startService(new Intent(this,RecordingService.class).setAction(action));}
    private void start(String action,String title,Uri uri){
        if(working){toast(tr("Дождись завершения текущей операции","Wait for the current operation to finish"));return;}
        if(RecordingService.START.equals(action)&&isRecording())return;
        boolean alreadyBusy=!RecordingService.START.equals(action)&&isBusy();
        closeSheet();release();
        Subjects.Item sub=currentSubject();
        Intent intent=new Intent(this,RecordingService.class).setAction(action).putExtra("course",sub.name)
            .putExtra("courseId",sub.id)
            .putExtra("language",language).putExtra("title",title).putExtra("id",recordId);
        if(uri!=null){
            if("content".equals(uri.getScheme())){
                intent.setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                intent.setClipData(ClipData.newRawUri("audio",uri));
            }else{
                intent.putExtra("uri",uri.toString());
            }
        }
        try{
            startForegroundService(intent);
            if(alreadyBusy&&!RecordingService.START.equals(action))toast(tr("Добавлено в очередь обработки","Added to processing queue"));
        }catch(Exception e){toast(RecordingService.reason(e));}
    }
    private void importAudio(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"audio/*","video/*","application/ogg"})
                .addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{internalActivityLaunch=true;startActivityForResult(i,PICK_AUDIO);}catch(ActivityNotFoundException e){internalActivityLaunch=false;toast(tr("На устройстве нет приложения для выбора файлов","No file picker app available"));}
    }
    private void choose(int code,String type,boolean multi){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(type).addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multi);
        try{internalActivityLaunch=true;startActivityForResult(i,code);}catch(ActivityNotFoundException e){internalActivityLaunch=false;toast(tr("На устройстве нет приложения для выбора файлов","No file picker app available"));}
    }
    private void importSheet(){
        LinearLayout b=bottom(tr("Импорт аудио","Import audio"));
        item(b,"voice",pendingName,tr("На этом устройстве","On this device"),null);gap(b,10);
        LinearLayout select=add(b,col());select.setBackground(shape(bg,20));selectors(select,this::importSheet);
        gap(b,18);pill(b,tr("Расшифровать","Transcribe"),()->start(IMPORT,pendingName.replaceFirst("\\.[^.]+$",""),pendingImport));
    }
    private void process(String label,Callable<File> task,java.util.function.Consumer<File> done){
        if(working){toast(tr("Дождись завершения текущей операции","Wait for the current operation to finish"));return;}
        working=true;
        LinearLayout b=bottom(label);dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);Dialog busySheet=dialog;
        WavyProgressView bar=new WavyProgressView();
        bar.setIndeterminate(true);put(b,bar,fill,18,0);
        io.execute(()->{
            try{
                File f=task.call();
                ui.post(()->{working=false;if(isDestroyed())return;busySheet.dismiss();
                    try{done.accept(f);}catch(Exception e){toast(RecordingService.reason(e));}});
            }catch(Exception e){
                ui.post(()->{working=false;if(isDestroyed())return;busySheet.dismiss();toast(RecordingService.reason(e));});
            }
        });
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(result!=RESULT_OK||data==null)return;
        Uri uri=data.getData();
        if(code==PICK_AUDIO&&uri!=null){
            pendingImport=uri;pendingName=Store.name(this,uri);importSheet();
        }else if(code==PICK_LANG_PACK&&uri!=null){
            process(tr("Импортирую языковой пакет","Importing language pack"),()->{
                LangPacks.importFile(this,uri);
                return null;
            },f->{
                toast(tr("Языковой пакет установлен","Language pack installed"));
                if(page.equals("langpacks"))renderLangPacks();
                else if(page.equals("settings"))settingsScreen();
            });
        }else if(code==PICK_FILES||code==PICK_PHOTOS){
            LinkedHashSet<Uri> uris=new LinkedHashSet<>();
            if(uri!=null)uris.add(uri);
            ClipData clip=data.getClipData();
            if(clip!=null)for(int j=0;j<clip.getItemCount();j++)if(clip.getItemAt(j).getUri()!=null)uris.add(clip.getItemAt(j).getUri());
            String id=attachmentId;
            if(uris.isEmpty()||!exists(id))return;
            int[] count={0};
            process(tr("Добавляю материалы","Adding materials"),()->{
                for(Uri u:uris){
                    if(!"content".equals(u.getScheme())||"org.locallecture.recorder.share".equals(u.getAuthority()))continue;
                    try{Materials.attach(this,id,u);count[0]++;}catch(Exception ignored){}
                }return null;
            },f->{detail(id,false);toast(tr("Добавлено файлов: "+count[0]+" из "+uris.size(),"Added files: "+count[0]+" of "+uris.size()));materials();});
        }else if(code==PICK_CALL_DIR&&uri!=null){
            previewCalls(uri,true);
        }else if(code==SAVE&&uri!=null&&saveFile!=null){
            File src=saveFile;
            process(tr("Сохраняю файл","Saving file"),()->{
                try(FileInputStream in=new FileInputStream(src);OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    Materials.copy(in,out);
                }return src;
            },f->toast(tr("Сохранено","Saved")));
        }
    }
    private void materials(){
        String id=recordId;
        LinearLayout b=bottom(tr("Материалы","Materials"));
        option(b,"attach",tr("Добавить файлы","Add files"),tr("Презентации, конспекты, PDF и другие файлы","Slides, notes, PDFs, and other files"),()->{attachmentId=id;choose(PICK_FILES,"*/*",true);});
        option(b,"plus",tr("Добавить фото","Add photos"),tr("Можно выбрать несколько","Multiple selection supported"),()->{attachmentId=id;choose(PICK_PHOTOS,"image/*",true);});
        File[] items=Materials.list(this,id);
        if(items.length>0){
            gap(b,10);heading(b,tr("Прикреплено · ","Attached · ")+items.length);
            for(File f:items){
                LinearLayout r=item(b,"text",f.getName(),android.text.format.Formatter.formatShortFileSize(this,f.length()),()->viewFile(f));
                action(r,"close",tr("Открепить ","Remove ")+f.getName(),()->confirm(tr("Удалить из записи копию «"+f.getName()+"»? Оригинал останется на месте.","Remove \""+f.getName()+"\" from this recording? The original file stays untouched."),()->{
                    if(!f.delete())toast(tr("Не удалось удалить копию","Failed to delete copy"));
                    else Materials.removePhotoRef(this,id,f.getName());
                    detail(id,false);materials();
                }));
            }
        }
        gap(b,13);pill(b,tr("Собрать ZIP","Create ZIP"),this::zipOptions);
    }
    private String mime(File f){
        String name=f.getName();int pos=name.lastIndexOf('.');
        String ext=pos>=0?name.substring(pos+1).toLowerCase(Locale.ROOT):"";
        if(ext.equals("zip"))return "application/zip";
        if(ext.equals("wav"))return "audio/wav";
        if(ext.equals("m4a"))return "audio/mp4";
        String type=ext.isEmpty()?null:MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        return type==null?"application/octet-stream":type;
    }
    private Uri fileUri(File f){return FileProvider.getUriForFile(this,"org.locallecture.recorder.share",f);}
    private void viewFile(File f){
        try{internalActivityLaunch=true;startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(fileUri(f),mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
        catch(Exception e){internalActivityLaunch=false;toast(tr("Не найдено приложение для открытия файла","No app found to open this file"));}
    }
    private void copyText(String content,String message){
        if(content==null||content.trim().isEmpty()){toast(tr("Текст пуст","Text is empty"));return;}
        android.content.ClipboardManager cm=getSystemService(android.content.ClipboardManager.class);
        if(cm==null){toast(tr("Буфер обмена недоступен","Clipboard unavailable"));return;}
        cm.setPrimaryClip(ClipData.newPlainText("Umarell",content.trim()));
        toast(message);
    }
    private void copyTranscript(boolean timed){
        copyText(Materials.transcriptWithPhotos(this,recordId,timed,false),timed?tr("Текст с таймкодами скопирован","Timestamped transcript copied"):tr("Расшифровка скопирована","Transcript copied"));
    }
    private void exports(){
        LinearLayout b=bottom(tr("Экспорт","Export"));
        option(b,"folder",tr("Полный архив","Full archive"),tr("ZIP с текстом и материалами","ZIP with transcript & materials"),this::zipOptions);
        if(Store.file(this,recordId,".segments").length()>0){
            option(b,"copy",tr("Скопировать текст","Copy text"),tr("В буфер обмена","To clipboard"),()->copyTranscript(false));
            option(b,"text",tr("Скопировать с таймкодами","Copy with timestamps"),tr("В буфер обмена","To clipboard"),()->copyTranscript(true));
            option(b,"text",tr("Расшифровка","Transcript"),"TXT",()->export("text",false,false));
            option(b,"clock",tr("Текст с таймкодами","Timestamped text"),"TXT",()->export("timed",false,false));
        }
        JSONObject m=Store.metadata(this,recordId);
        if(PublicStore.hasAudio(this,recordId,m)){
            String fmt=Store.file(this,recordId,".wav").length()>Wave.HEADER?"WAV":PublicStore.audioExt(m).substring(1).toUpperCase(Locale.ROOT);
            option(b,"voice",tr("Аудиозапись","Audio file"),PublicStore.audioUri(m)!=null?fmt+" · "+PublicStore.DISPLAY_PATH:fmt,()->export("audio",true,false));
        }
    }
    private void zipOptions(){
        LinearLayout b=bottom(tr("Полный архив","Full archive"));
        JSONObject m=Store.metadata(this,recordId);
        boolean has=Store.file(this,recordId,".segments").length()>0;
        boolean hasAudio=PublicStore.hasAudio(this,recordId,m);
        int n=Materials.list(this,recordId).length;
        add(b,text((has?tr("Расшифровка, таймкоды и сведения о записи.","Transcript, timestamps, and recording info."):tr("Текста пока нет. В архив войдут сведения о записи.","No transcript yet. Archive will contain recording info."))+
            tr("\nПрикреплённых файлов: ","\nAttached files: ")+n,15,fg));gap(b,13);
        CheckBox audio=new CheckBox(b.getContext());audio.setTextColor(fg);audio.setTextSize(15);
        audio.setButtonTintList(android.content.res.ColorStateList.valueOf(accent));
        if(hasAudio){
            long bytes=PublicStore.audioSize(this,recordId,m);
            audio.setText(tr(" Включить аудио · "," Include audio · ")+android.text.format.Formatter.formatShortFileSize(this,bytes));
            audio.setChecked(!has);put(b,audio,fill,48,0);gap(b,12);
        }else{
            audio.setChecked(false);
        }
        pill(b,tr("Поделиться ZIP","Share ZIP"),()->export("zip",hasAudio&&audio.isChecked(),true));
        option(b,"import",tr("Сохранить ZIP на телефон","Save ZIP to device"),null,()->export("zip",hasAudio&&audio.isChecked(),false));
    }
    private void export(String kind,boolean audio,boolean send){
        String id=recordId;
        process(tr("Подготовка файла","Preparing file"),()->Materials.export(this,id,kind,audio),f->{
            if(send){share(f);return;}
            if(kind.equals("zip")){save(f);return;}
            LinearLayout b=bottom(tr("Готово","Ready"));
            option(b,"share",tr("Поделиться","Share"),f.getName(),()->share(f));
            option(b,"import",tr("Сохранить на телефон","Save to device"),null,()->save(f));
        });
    }
    private void share(File f){
        Uri u=fileUri(f);
        Intent i=new Intent(Intent.ACTION_SEND).setType(mime(f)).putExtra(Intent.EXTRA_STREAM,u)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("Umarell",u));
        internalActivityLaunch=true;
        try{startActivity(Intent.createChooser(i,tr("Поделиться","Share")));}catch(Exception e){internalActivityLaunch=false;toast(tr("Не удалось открыть меню «Поделиться»","Cannot open share sheet"));}
    }
    private void save(File f){
        saveFile=f;internalActivityLaunch=true;
        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(mime(f)).putExtra(Intent.EXTRA_TITLE,f.getName()),SAVE);}
        catch(Exception e){internalActivityLaunch=false;toast(tr("Не удалось открыть сохранение","Cannot open save dialog"));}
    }


    private void backDetail(){if(fromArchive)archive(ANIM_BACK);else home(ANIM_BACK);}
    private void more(){
        String id=recordId;
        JSONObject meta=Store.metadata(this,id);
        boolean hasAudio=PublicStore.hasAudio(this,id,meta);
        boolean hasText=PublicStore.hasText(this,id);
        LinearLayout b=bottom(tr("Запись","Recording"));
        option(b,"edit",tr("Переименовать","Rename"),null,()->{
            LinearLayout panel=bottom(tr("Название записи","Recording title"));
            JSONObject m=Store.metadata(this,id);
            EditText input=field(panel,tr("Название","Title"),name(m),false);gap(panel,15);
            pill(panel,tr("Сохранить","Save"),()->{
                String newName=input.getText().toString().trim();if(newName.isEmpty())return;
                try{m.put("title",newName);Store.save(this,id,m);PublicStore.syncMeta(this,id,m);detail(id,false);}catch(Exception e){toast(RecordingService.reason(e));}
            });
        });
        option(b,"layers",tr("Сменить тему","Change topic"),tr("Переложить запись в другую папку","Move recording to another folder"),()->moveRecordSheet(id));
        if(hasAudio)option(b,"voice",tr("Расшифровать заново","Transcribe again"),tr("Выбрать тему и язык","Choose topic and language"),this::retry);
        if(hasAudio&&hasText){
            String sz=android.text.format.Formatter.formatShortFileSize(this,PublicStore.audioSize(this,id,meta));
            option(b,"voice",tr("Удалить только аудио","Delete audio only"),tr("Оставить расшифровку · освободит ~"+sz,"Keep transcript · frees ~"+sz),()->confirm(tr("Удалить аудиозапись (~"+sz+") и оставить только текст расшифровки?","Delete audio (~"+sz+") and keep only the transcript?"),()->{
                release();try{Materials.deleteAudioOnly(this,id);detail(id,false);toast(tr("Аудио удалено, текст сохранён","Audio deleted, transcript kept"));}catch(Exception e){toast(RecordingService.reason(e));}
            }));
            option(b,"text",tr("Удалить только расшифровку","Delete transcript only"),tr("Оставить аудиозапись","Keep audio file"),()->confirm(tr("Удалить расшифровку? Аудиозапись сохранится, её можно будет расшифровать позже.","Delete transcript? Audio will remain and can be transcribed later."),()->{
                try{Materials.deleteTranscriptOnly(this,id);detail(id,false);toast(tr("Расшифровка удалена","Transcript deleted"));}catch(Exception e){toast(RecordingService.reason(e));}
            }));
        }
        option(b,"trash",tr("Удалить запись целиком","Delete recording"),null,()->{
            Haptics.heavy(this);
            scheduleDeleteRecording(id,true);
        });
    }
    private void moveRecordSheet(String id){
        moveRecordSheet(id,()->detail(id,false));
    }
    private void moveRecordSheet(String id,Runnable afterMove){
        JSONObject m=Store.metadata(this,id);
        String current=Subjects.normalizeCourseName(m.optString("course",""));
        java.util.function.Consumer<Subjects.Item> move=subject->{
            try{
                m.put("course",subject.name);
                if(!Subjects.CALLS_NAME.equals(subject.name))m.remove("subtopic");
                Store.save(this,id,m);PublicStore.syncMeta(this,id,m);
                Haptics.confirm(this);
                if(afterMove!=null)afterMove.run();
                toast(tr("Перемещено: ","Moved: ")+L10n.topic(isEn,subject.name));
            }catch(Exception e){toast(RecordingService.reason(e));}
        };
        LinearLayout b=bottom(tr("Папка темы","Topic folder"),box->newSubjectRow(box,()->move.accept(currentSubject())));
        for(Subjects.Item item:Subjects.load(prefs))
            option(b,item.name.equals(current)?"check":null,L10n.topic(isEn,item.name),"",()->move.accept(item));
    }
    private void retry(){
        LinearLayout b=bottom(tr("Повторная расшифровка","Re-transcribe"));
        add(b,text(tr("Готовый текст заменит предыдущую версию. Аудио и материалы сохранятся.","The new transcript will replace the previous one. Audio and materials are kept."),14,muted));
        gap(b,14);selectors(b,this::retry);gap(b,14);pill(b,tr("Расшифровать","Transcribe"),()->start(RETRY,"",null));
    }
    private void detail(String id,boolean autoPlay){detail(id,autoPlay,ANIM_NONE);}
    private void detail(String id,boolean autoPlay,int anim){
        startPage("detail",anim);recordId=id;
        File wav=Store.file(this,id,".wav");
        JSONObject m=Store.metadata(this,id);
        boolean hasAudio=PublicStore.hasAudio(this,id,m);
        LinearLayout h=head(material?"":tr("ЗАПИСЬ","RECORDING"),this::backDetail);
        if(!material){
            View sh=put(h,icon("share",18,fg),42,42,0);
            GradientDrawable sBg=shape(tonalBg,21);if(!dark)sBg.setStroke(Math.max(1,dp(0.5f)),rule);sh.setBackground(sBg);
            hit(sh,tr("Экспорт","Export"),this::exports);
            gap(h,8);
            View mr=put(h,icon("more",18,fg),42,42,0);
            GradientDrawable mBg=shape(tonalBg,21);if(!dark)mBg.setStroke(Math.max(1,dp(0.5f)),rule);mr.setBackground(mBg);
            hit(mr,tr("Ещё","More"),this::more);
        }else{
            View sh=put(h,icon("share",19,tonalFg),40,40,0);
            sh.setBackground(shape(tonalBg,20));
            hit(sh,tr("Экспорт","Export"),this::exports);
            gap(h,8);
            View mr=put(h,icon("more_vert",19,tonalFg),40,40,0);
            mr.setBackground(shape(tonalBg,20));
            hit(mr,tr("Ещё","More"),this::more);
        }
        String shownTitle=name(m);
        TextView title=add(root,text(shownTitle,26,fg));title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);
        if(!material)title.setTypeface(Typeface.SERIF);
        else title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        gap(root,5);
        String courseName=L10n.topic(isEn,Subjects.normalizeCourseName(m.optString("course","")));
        String subName=L10n.topic(isEn,m.optString("subtopic","").trim());
        String metaStr=courseName+(subName.isEmpty()?"":" · "+subName)+" · "+date(m)+" · "+m.optString("language","ru").toUpperCase(Locale.ROOT);
        TextView metaLine=add(root,!material?mono(metaStr.toUpperCase(Locale.ROOT),10.5f,muted):text(metaStr,13,muted));
        if(!material)metaLine.setLetterSpacing(0.05f);
        hit(metaLine,tr("Сменить тему","Change topic"),()->moveRecordSheet(id));
        gap(root,14);
        speed=savedSpeed();
        if(hasAudio){
            FrameLayout playerCard=new FrameLayout(this);
            int cardRad=material?28:26;
            GradientDrawable pBg=shape(card,cardRad);
            if(!material&&!dark)pBg.setStroke(Math.max(1,dp(0.5f)),rule);
            playerCard.setBackground(pBg);
            playerCard.setOutlineProvider(new ViewOutlineProvider(){
                @Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(cardRad));}
            });
            playerCard.setClipToOutline(true);
            add(root,playerCard);
            LinearLayout box=col();pad(box,0,12,0,14);
            playerCard.addView(box,new FrameLayout.LayoutParams(fill,wrap));
            GestureDetector dtDetector=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
                @Override public boolean onDown(MotionEvent e){return true;}
                @Override public boolean onSingleTapUp(MotionEvent e){
                    int side=e.getX()<box.getWidth()*0.5f?-1:1;
                    if(seekAccSide==side&&seekBadgeHide!=null){
                        doubleTapSeek(side*5);
                        return true;
                    }
                    return false;
                }
                @Override public boolean onDoubleTap(MotionEvent e){
                    doubleTapSeek(e.getX()<box.getWidth()*0.5f?-5:5);
                    return true;
                }
            });
            box.setOnTouchListener((v,ev)->{dtDetector.onTouchEvent(ev);return true;});
            meter=put(box,new Signal(WAVE_PLAYER),fill,material?78:80,0);
            playDuration=(int)Math.min(Integer.MAX_VALUE,PublicStore.durationMs(this,id,m));
            meter.setContentDescription(tr("Перемотка записи","Seek audio"));
            meter.setClickable(true);meter.setFocusable(true);
            meter.previewSeek=this::previewDrag;
            meter.seek=this::commitDrag;
            meter.cancelSeek=this::cancelDrag;
            meter.doubleTapStep=this::doubleTapSeek;
            LinearLayout pos=add(box,row());
            if(!material){
                // Concept 2 tight centered time: 00:00 / 00:32
                pos.setGravity(CENTER);pad(pos,18,6,18,12);
                position=mono("00:00",11.5f,fg);addInline(pos,position);
                addInline(pos,mono(" / "+shortTime(playDuration),11.5f,muted));
            }else{
                // Concept A flush left/right tabular sans-serif timestamps (no wide colon!)
                pad(pos,18,6,18,12);
                position=tnum("00:00",12,muted);addInline(pos,position);spring(pos);addInline(pos,tnum(shortTime(playDuration),12,muted));
            }
            if(material){
                // Concept A / Pixel Recorder 4.2 transport: [-10] [PLAY] [+10] [1x]
                LinearLayout bar=add(box,row());bar.setGravity(CENTER);
                skip(bar,-10);gap(bar,10);
                playControl=put(bar,row(),102,60,0);
                playControl.setBackground(shape(primary,30));playControl.setGravity(CENTER);
                hit(playControl,tr("Воспроизвести","Play"),this::toggle);playIcon();
                gap(bar,10);skip(bar,10);gap(bar,10);
                TextView rate=put(bar,text(speedLabel(speed),14,tonalFg),48,60,0);rate.setGravity(CENTER);
                rate.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
                rate.setBackground(shape(tonalBg,16));
                hit(rate,tr("Скорость воспроизведения","Playback speed"),()->cycleSpeed(rate));
            }else{
                // Concept 2 Nothing transport: Play strictly DEAD CENTER on card axis, 1x pill pinned cleanly at right!
                FrameLayout barWrap=new FrameLayout(this);
                LinearLayout centerGroup=row();centerGroup.setGravity(CENTER);
                skip(centerGroup,-10);gap(centerGroup,16);
                playControl=put(centerGroup,row(),54,54,0);
                playControl.setBackground(shape(fg,27));playControl.setGravity(CENTER);
                hit(playControl,tr("Воспроизвести","Play"),this::toggle);playIcon();
                gap(centerGroup,16);skip(centerGroup,10);
                barWrap.addView(centerGroup,new FrameLayout.LayoutParams(wrap,wrap,CENTER));
                TextView rate=mono(speedLabel(speed),11,bg);rate.setGravity(CENTER);
                rate.setTypeface(Typeface.create(Typeface.MONOSPACE,Typeface.BOLD));
                rate.setBackground(shape(fg,13));
                hit(rate,tr("Скорость воспроизведения","Playback speed"),()->cycleSpeed(rate));
                FrameLayout.LayoutParams rlpSpeed=new FrameLayout.LayoutParams(dp(44),dp(26),CENTER_VERTICAL|END);
                rlpSpeed.setMarginEnd(dp(16));
                barWrap.addView(rate,rlpSpeed);
                put(box,barWrap,fill,56,0);
            }

            seekBadgeLeft=mono("",13,Color.WHITE);
            seekBadgeLeft.setBackground(shape(0xD8111113,16));
            pad(seekBadgeLeft,12,7,12,7);
            seekBadgeLeft.setVisibility(View.GONE);
            FrameLayout.LayoutParams slp=new FrameLayout.LayoutParams(wrap,wrap,TOP|Gravity.START);
            slp.setMargins(dp(18),dp(28),0,0);
            playerCard.addView(seekBadgeLeft,slp);

            seekBadgeRight=mono("",13,Color.WHITE);
            seekBadgeRight.setBackground(shape(0xD8111113,16));
            pad(seekBadgeRight,12,7,12,7);
            seekBadgeRight.setVisibility(View.GONE);
            FrameLayout.LayoutParams rlp=new FrameLayout.LayoutParams(wrap,wrap,TOP|END);
            rlp.setMargins(0,dp(28),dp(18),0);
            playerCard.addView(seekBadgeRight,rlp);
        }else{
            meter=null;position=null;playControl=null;playDuration=0;
            LinearLayout box=add(root,row());box.setBackground(shape(card,20));pad(box,16,14,16,14);
            put(box,icon("text",20,muted),24,24,0);gap(box,12);
            String message=m.optBoolean("audioDeleted",false)?tr("Аудио удалено · сохранена только расшифровка","Audio deleted · transcript only"):
                    tr("Аудио недоступно. Когда файл снова будет доступен, открой запись ещё раз.","Audio unavailable. Reopen this recording once the file is accessible again.");
            put(box,text(message,14,muted),0,wrap,1);
        }
        gap(root,12);
        int n=Materials.list(this,id).length;
        if(material){
            // Android 16 Expressive segmented action rows with matching optical icon weights
            LinearLayout attach=item(root,"text",tr("Материалы","Materials"),null,this::materials);
            attach.setBackground(segmentedBg(0,2,card));pad(attach,16,10,14,10);
            addInline(attach,text(n>0?String.valueOf(n):tr("Добавить","Add"),13,muted));gap(attach,6);
            put(attach,icon("next",16,muted),18,20,0);
            gap(root,3);
            LinearLayout zip=item(root,"archive_box",tr("Полный архив","Full archive"),null,this::zipOptions);
            zip.setBackground(segmentedBg(1,2,card));pad(zip,16,10,14,10);
            addInline(zip,tnum("ZIP",12,muted));gap(zip,6);
            put(zip,icon("next",16,muted),18,20,0);
            gap(root,12);
        }else{
            // Compact grouped Nothing card for Materials + Full archive so TRANSCRIPT stays visible on first screen!
            LinearLayout actCard=add(root,col());
            GradientDrawable acBg=shape(card,18);acBg.setStroke(Math.max(1,dp(0.65f)),dark?0xFF202024:rule);
            actCard.setBackground(acBg);pad(actCard,14,2,14,2);
            LinearLayout attach=item(actCard,"text",tr("Материалы","Materials"),null,this::materials);
            attach.setMinimumHeight(dp(44));pad(attach,2,6,2,6);
            addInline(attach,text(n>0?String.valueOf(n):tr("Добавить","Add"),13,muted));gap(attach,6);
            put(attach,icon("next",14,muted),16,16,0);
            line(actCard);
            LinearLayout zip=item(actCard,"archive_box",tr("Полный архив","Full archive"),null,this::zipOptions);
            zip.setMinimumHeight(dp(44));pad(zip,2,6,2,6);
            addInline(zip,mono("ZIP",12,muted));gap(zip,6);put(zip,icon("share",15,fg),16,16,0);
            gap(root,10);
        }
        List<Materials.PhotoItem> photoList=Materials.photos(this,id);
        detailPhotos.clear();
        detailPhotos.addAll(photoList);
        if(!photoList.isEmpty()){
            heading(root,tr("Фото по времени · ","Timestamped photos · ")+photoList.size());
            HorizontalScrollView pScroll=new HorizontalScrollView(this);
            pScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout strip=row();
            pScroll.addView(strip);
            add(root,pScroll);
            int token=generation;
            int thumbSz=material?84:76;
            for(Materials.PhotoItem ph:photoList){
                FrameLayout cardBox=new FrameLayout(this);
                int pRad=material?16:14;
                GradientDrawable cbBg=shape(card,pRad);
                cbBg.setStroke(Math.max(1,dp(1)),dark?0xFF343A40:rule);
                cardBox.setBackground(cbBg);
                cardBox.setOutlineProvider(new ViewOutlineProvider(){
                    @Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(pRad));}
                });
                cardBox.setClipToOutline(true);
                ImageView iv=new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                cardBox.addView(iv,new FrameLayout.LayoutParams(fill,fill));
                TextView stamp=material?tnum(shortTime(ph.atMs),10.5f,Color.WHITE):mono(shortTime(ph.atMs),10,Color.WHITE);
                stamp.setBackground(shape(0xB3000000,material?10:8));
                pad(stamp,6,2,6,2);
                FrameLayout.LayoutParams tlp=new FrameLayout.LayoutParams(wrap,wrap,BOTTOM|Gravity.START);
                tlp.setMargins(dp(6),0,0,dp(6));
                cardBox.addView(stamp,tlp);
                if(hasAudio){
                    stamp.setOnClickListener(v->{seek(ph.atMs,true);toast(tr("Перемотка к ","Seek to ")+shortTime(ph.atMs));});
                    cardBox.setOnLongClickListener(v->{seek(ph.atMs,true);toast(tr("Перемотка к ","Seek to ")+shortTime(ph.atMs));return true;});
                }
                hit(cardBox,tr("Фото ","Photo ")+shortTime(ph.atMs),()->viewFile(ph.file));
                LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(dp(thumbSz),dp(thumbSz));
                clp.setMarginEnd(dp(10));
                strip.addView(cardBox,clp);
                io.execute(()->{
                    Bitmap bmp=decodeThumb(ph.file,dp(140));
                    if(bmp!=null)ui.post(()->{if(generation==token&&!isDestroyed())iv.setImageBitmap(bmp);});
                });
            }
            gap(root,8);
        }
        ArrayList<String> markList=new ArrayList<>();
        for(String s:Store.text(Store.file(this,id,".marks")).split("\n")){
            if(s.trim().split(":").length==3)markList.add(s.trim());
        }
        if(!markList.isEmpty()&&hasAudio){
            LinearLayout mk=item(root,"mark",tr("Метки","Marks"),null,()->{
                LinearLayout list=bottom(tr("Метки","Marks"));
                for(String s:markList){
                    String[] a=s.split(":");
                    long at=Long.parseLong(a[0])*3600+Long.parseLong(a[1])*60+Long.parseLong(a[2]);
                    option(list,"play",s,null,()->seek(at*1000,true));
                }
            });
            mk.setMinimumHeight(dp(material?54:44));
            if(material){mk.setBackground(shape(card,18));pad(mk,16,10,14,10);}
            else{pad(mk,2,6,2,6);}
            addInline(mk,text(String.valueOf(markList.size()),13,muted));gap(mk,6);
            put(mk,icon("next",15,muted),16,16,0);
            if(material)gap(root,10);
        }
        offsets.clear();lines.clear();cues.clear();cueRows.clear();currentLine=-1;cueStart=0;
        File segments=Store.file(this,id,".segments");
        boolean unfinished=!segments.exists();
        if(unfinished)segments=Store.file(this,id,".partial");
        for(String row:Store.text(segments).split("\n")){
            int p=row.indexOf('\t');if(p<=0)continue;
            try{offsets.add(Long.parseLong(row.substring(0,p)));lines.add(row.substring(p+1));}catch(NumberFormatException ignored){}
        }
        LinearLayout transcriptHost=root;
        if(material){
            transcriptHost=add(root,col());
            transcriptHost.setBackground(shape(card,24));
            pad(transcriptHost,16,6,16,14);
        }
        LinearLayout heading=put(transcriptHost,row(),fill,46,0);
        if(!material){
            TextView th=put(heading,mono(tr("РАСШИФРОВКА","TRANSCRIPT"),11,muted),0,wrap,1);
            th.setLetterSpacing(0.11f);
        }else{
            TextView th=put(heading,text(tr("Расшифровка","Transcript"),16,fg),0,wrap,1);
            th.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        }
        if(!lines.isEmpty()){
            int icSz=material?20:18;
            put(heading,hit(icon("search",icSz,fg),tr("Поиск по расшифровке","Search transcript"),this::searchTranscript),40,40,0);
            put(heading,hit(icon("copy",icSz,fg),tr("Копировать текст","Copy text"),()->copyTranscript(false)),40,40,0);
            editToggleBox=put(heading,row(),40,40,0);editToggleBox.setGravity(CENTER);
            hit(editToggleBox,tr("Редактировать текст","Edit text"),()->{
                editMode=!editMode;updateEditIcon();
                toast(editMode?tr("Нажми на фрагмент, чтобы исправить текст","Tap a segment to edit text"):tr("Режим правки выключен","Edit mode off"));
            });
            updateEditIcon();
        }else editToggleBox=null;
        cueBox=add(transcriptHost,col());
        if(unfinished||lines.isEmpty()){
            add(transcriptHost,text(hasAudio?(unfinished?tr("Расшифровка удалена или не завершена. Аудио доступно.","Transcript removed or incomplete. Audio is available."):tr("Речь не распознана. Попробуй другой язык.","No speech detected. Try another language.")):tr("Текст расшифровки пуст.","Transcript is empty."),15,muted));
            if(hasAudio){gap(transcriptHost,15);pill(transcriptHost,tr("Расшифровать","Transcribe"),this::retry);}
        }
        if(!lines.isEmpty())drawCues(0,false);
        if(!hasAudio)return;
        try{
            Uri pub=PublicStore.audioUri(m);
            player=new MediaPlayer();
            if(wav.length()>Wave.HEADER){
                if(unfinished)Wave.repair(wav);
                player.setDataSource(wav.getAbsolutePath());
            }else if(pub!=null){
                player.setDataSource(this,pub);
            }else throw new IOException(tr("Аудио не найдено","Audio not found"));
            player.setOnPreparedListener(mp->{
                if(player!=mp)return;
                prepared=true;
                applySpeed();
                if(pendingSeekMs>=0){
                    long target=pendingSeekMs;boolean go=pendingSeekPlay;
                    pendingSeekMs=-1;pendingSeekPlay=false;
                    seek(target,go);
                }else if(autoPlay&&started){
                    if(scrubbing)resumeAfterDrag=true;else toggle();
                }
            });
            player.setOnSeekCompleteListener(mp->{
                if(mp!=player)return;
                waitingForSeek=false;
                if(!scrubbing&&prepared)updatePosition(mp.getCurrentPosition());
            });
            player.setOnCompletionListener(mp->{if(mp==player&&!scrubbing){mp.seekTo(0);playIcon();}});
            player.setOnErrorListener((mp,what,extra)->{
                if(mp==player){prepared=false;waitingForSeek=false;toast(tr("Ошибка воспроизведения","Playback error"));}
                return true;
            });
            player.prepareAsync();
        }catch(Exception e){toast(tr("Не удалось открыть аудио","Failed to open audio"));}
        String savedPeaks=m.optString("peaks","");
        if(savedPeaks.length()==75){
            for(int j=0;j<75;j++)meter.levels[j]=Math.max(0,Math.min(7,savedPeaks.charAt(j)-'0'));
            meter.invalidate();
        }else if(wav.length()>Wave.HEADER||".wav".equals(PublicStore.audioExt(m))){
            int token=generation;
            io.execute(()->{
                int[] heights=new int[75];
                char[] encoded=new char[75];
                try(PublicStore.AudioReader r=PublicStore.openReader(this,id,m)){
                    byte[] sample=new byte[6400];
                    long len=Math.max(0,r.length()-Wave.HEADER);
                    for(int j=0;j<75;j++){
                        r.seek(Wave.HEADER+((len*j/75)&~1L));int count=r.read(sample,0,sample.length);int hi=0;
                        for(int i=1;i<count;i+=2)hi=Math.max(hi,Math.abs((sample[i-1]&255)|(sample[i]<<8)));
                        int v=Math.max(0,Math.min(7,(int)Math.ceil(Math.sqrt(hi/32768.)*7)));
                        heights[j]=v;encoded[j]=(char)('0'+v);
                    }
                    try{JSONObject cur=Store.metadata(this,id);cur.put("peaks",new String(encoded));Store.save(this,id,cur);}catch(Exception ignored){}
                    ui.post(()->{if(generation==token){System.arraycopy(heights,0,meter.levels,0,75);meter.invalidate();}});
                }catch(IOException ignored){}
            });
        }
    }
    private Bitmap decodeThumb(File f,int maxPx){
        try{
            BitmapFactory.Options opts=new BitmapFactory.Options();
            opts.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(f.getAbsolutePath(),opts);
            int w=opts.outWidth, h=opts.outHeight;
            if(w<=0||h<=0)return null;
            int sample=1;
            while(w/(sample*2)>=maxPx&&h/(sample*2)>=maxPx)sample*=2;
            opts.inJustDecodeBounds=false;
            opts.inSampleSize=sample;
            Bitmap raw=BitmapFactory.decodeFile(f.getAbsolutePath(),opts);
            if(raw==null)return null;
            int deg=0;
            try{
                int o=new ExifInterface(f.getAbsolutePath()).getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL);
                if(o==ExifInterface.ORIENTATION_ROTATE_90)deg=90;
                else if(o==ExifInterface.ORIENTATION_ROTATE_180)deg=180;
                else if(o==ExifInterface.ORIENTATION_ROTATE_270)deg=270;
            }catch(Exception ignored){}
            if(deg==0)return raw;
            Matrix m=new Matrix();m.postRotate(deg);
            Bitmap rotated=Bitmap.createBitmap(raw,0,0,raw.getWidth(),raw.getHeight(),m,true);
            if(rotated!=raw)raw.recycle();
            return rotated;
        }catch(Throwable e){return null;}
    }
    private float savedSpeed(){
        float s=prefs.getFloat("play_speed",1f);
        return (s==1.25f||s==1.5f||s==2f)?s:1f;
    }
    private String speedLabel(float s){return (s==(int)s?Integer.toString((int)s):Float.toString(s))+"×";}
    private void applySpeed(){
        if(!prepared||player==null||speed==1f)return;
        try{
            boolean on=player.isPlaying();
            player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed));
            if(!on)player.pause();
        }catch(Exception ignored){}
    }
    private LinearLayout cueBox;
    private int cueStart;
    private final List<String> lines=new ArrayList<>();
    private void searchTranscript(){
        LinearLayout b=bottom(tr("Поиск по расшифровке","Search transcript"));
        EditText input=field(b,tr("Слово или фраза","Word or phrase"),"",false);
        input.setSingleLine(true);
        TextView count=add(b,text(tr("Введи слово или фразу","Enter a word or phrase"),13,muted));
        LinearLayout matches=add(b,col());
        input.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int before,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int after){
                matches.removeAllViews();
                String q=s.toString().trim().toLowerCase(Locale.ROOT);
                if(q.isEmpty()){count.setText(tr("Введи слово или фразу","Enter a word or phrase"));return;}
                int found=0;
                for(int i=0;i<lines.size();i++){
                    if(!lines.get(i).toLowerCase(Locale.ROOT).contains(q))continue;
                    found++;
                    if(found>100)continue;
                    final int idx=i;
                    option(matches,"clock",shortTime(offsets.get(i)),lines.get(i),()->{
                        closeSheet();
                        int target=(idx/PAGE_SIZE)*PAGE_SIZE;
                        drawCues(target,false);
                        int row=idx-cueStart;
                        if(row>=0&&row<cueRows.size()){
                            View hit=cueRows.get(row);
                            hit.post(()->{if(scroll!=null&&cueBox!=null)scroll.smoothScrollTo(0,Math.max(0,cueBox.getTop()+hit.getTop()-dp(80)));});
                        }
                        if(playControl!=null)seek(offsets.get(idx),true);
                    });
                }
                count.setText(found==0?tr("Совпадений нет","No matches"):found>100?tr("Найдено: "+found+" · показаны первые 100","Found: "+found+" · showing first 100"):tr("Найдено: ","Found: ")+found);
            }
            public void afterTextChanged(Editable s){}
        });
        focusField(input);
    }
    private void updateEditIcon(){
        if(editToggleBox==null)return;
        editToggleBox.removeAllViews();
        put(editToggleBox,icon("edit",material?20:18,editMode?accentText:fg),24,24,0);
        editToggleBox.setContentDescription(editMode?tr("Завершить правку","Done editing"):tr("Редактировать текст","Edit text"));
    }
    private void editCueSheet(int index){
        if(index<0||index>=lines.size())return;
        String id=recordId;
        LinearLayout b=bottom(tr("Фрагмент · ","Segment · ")+shortTime(offsets.get(index)));
        EditText input=field(b,tr("Текст фрагмента","Segment text"),lines.get(index),true);
        gap(b,16);
        pill(b,tr("Сохранить","Save"),()->{
            String updated=input.getText().toString().replaceAll("\\s+"," ").trim();
            if(updated.isEmpty()){toast(tr("Текст пуст — удали фрагмент ниже","Text is empty — delete segment below"));return;}
            lines.set(index,updated);
            try{
                Materials.saveSegments(this,id,offsets,lines);
                closeSheet();drawCues(cueStart,false);toast(tr("Сохранено","Saved"));
            }catch(Exception e){toast(RecordingService.reason(e));}
        });
        option(b,"copy",tr("Копировать фрагмент","Copy segment"),null,()->copyText(input.getText().toString(),tr("Фрагмент скопирован","Segment copied")));
        option(b,"trash",tr("Удалить фрагмент","Delete segment"),null,()->confirm(tr("Удалить этот фрагмент из расшифровки?","Delete this segment from the transcript?"),()->{
            offsets.remove(index);lines.remove(index);
            try{
                Materials.saveSegments(this,id,offsets,lines);
                if(lines.isEmpty())detail(id,false);
                else drawCues(Math.min(cueStart,Math.max(0,((lines.size()-1)/PAGE_SIZE)*PAGE_SIZE)),false);
                toast(tr("Фрагмент удалён","Segment deleted"));
            }catch(Exception e){toast(RecordingService.reason(e));}
        }));
    }
    private void drawCues(int start,boolean scrollTop){
        cueBox.removeAllViews();cues.clear();cueRows.clear();currentLine=-1;
        if(lines.isEmpty())return;
        cueStart=Math.max(0,Math.min(start,((lines.size()-1)/PAGE_SIZE)*PAGE_SIZE));
        int end=Math.min(lines.size(),cueStart+PAGE_SIZE);
        if(lines.size()>PAGE_SIZE){
            TextView info=add(cueBox,mono(tr("Фрагменты "+(cueStart+1)+"–"+end+" из "+lines.size(),"Segments "+(cueStart+1)+"–"+end+" of "+lines.size()),12,muted));
            pad(info,0,2,0,8);
        }
        if(cueStart>0)option(cueBox,"back",tr("Предыдущие фрагменты","Previous segments"),null,()->drawCues(Math.max(0,cueStart-PAGE_SIZE),true));
        boolean textOnly=playControl==null;
        int photoIdx=0;
        if(cueStart>0){
            long firstAt=offsets.get(cueStart);
            while(photoIdx<detailPhotos.size()&&detailPhotos.get(photoIdx).atMs<firstAt)photoIdx++;
        }
        int token=generation;
        for(int i=cueStart;i<end;i++){
            final int idx=i;
            final long at=offsets.get(i);
            while(photoIdx<detailPhotos.size()&&detailPhotos.get(photoIdx).atMs<at){
                addInlinePhotoRow(detailPhotos.get(photoIdx++),textOnly,token);
            }
            LinearLayout r;
            TextView time,label;
            if(material){
                // Concept A Expressive transcript: compact tonal timestamp badge above crisp readable paragraph
                r=add(cueBox,col());pad(r,0,8,0,10);
                time=tnum(shortTime(at),11.5f,tonalFg);
                time.setBackground(shape(tonalBg,10));pad(time,8,3,8,3);
                put(r,time,wrap,wrap,0);gap(r,6);
                label=add(r,text(lines.get(i),15,textOnly?fg:muted));
                label.setLineSpacing(dp(3),1.15f);
            }else{
                r=add(cueBox,row());r.setGravity(TOP);pad(r,0,10,0,11);
                time=mono(shortTime(at),11,muted);pad(time,0,4,0,0);
                addInline(r,time);gap(r,12);
                label=put(r,text(lines.get(i),15.5f,textOnly?fg:muted),0,wrap,1);
                label.setLineSpacing(dp(3),1.12f);
            }
            cues.add(new TextView[]{time,label});
            cueRows.add(r);
            hit(r,null,()->{if(editMode)editCueSheet(idx);else if(!textOnly){Haptics.tick(this);seek(at,true);}});
            r.setOnLongClickListener(v->{copyPhrase(idx,r);return true;});
        }
        if(end==lines.size()){
            while(photoIdx<detailPhotos.size()){
                addInlinePhotoRow(detailPhotos.get(photoIdx++),textOnly,token);
            }
        }
        if(end<lines.size())option(cueBox,"next",tr("Следующие фрагменты","Next segments"),null,()->drawCues(cueStart+PAGE_SIZE,true));
        if(scrollTop)scroll.scrollTo(0,0);
        if(!textOnly)highlightPosition(prepared&&player!=null?player.getCurrentPosition():0,false);
    }
    private void addInlinePhotoRow(Materials.PhotoItem ph,boolean textOnly,int token){
        LinearLayout r=add(cueBox,row());r.setGravity(CENTER_VERTICAL);pad(r,0,6,0,8);
        TextView time=mono(shortTime(ph.atMs),11,accentText);
        addInline(r,time);gap(r,12);
        LinearLayout box=put(r,row(),0,wrap,1);
        GradientDrawable phBg=shape(card,16);if(!material)phBg.setStroke(Math.max(1,dp(0.8f)),rule);
        box.setBackground(phBg);pad(box,8,8,10,8);
        FrameLayout thumbWrap=new FrameLayout(this);
        thumbWrap.setBackgroundColor(bg);
        thumbWrap.setOutlineProvider(new ViewOutlineProvider(){
            @Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(12));}
        });
        thumbWrap.setClipToOutline(true);
        ImageView iv=new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbWrap.addView(iv,new FrameLayout.LayoutParams(fill,fill));
        put(box,thumbWrap,52,52,0);gap(box,10);
        LinearLayout labels=put(box,col(),0,wrap,1);
        single(add(labels,text(tr("Фото · ","Photo · ")+shortTime(ph.atMs),14,fg)));
        gap(labels,2);
        single(add(labels,text(ph.file.getName(),12,muted)));
        hit(box,tr("Фото ","Photo ")+shortTime(ph.atMs),()->viewFile(ph.file));
        if(!textOnly){
            box.setOnLongClickListener(v->{seek(ph.atMs,true);toast(tr("Перемотка к ","Seek to ")+shortTime(ph.atMs));return true;});
            View playBtn=put(box,icon("play",16,fg),34,34,0);
            playBtn.setBackground(shape(bg,17));
            hit(playBtn,tr("Перемотать к ","Seek to ")+shortTime(ph.atMs),()->seek(ph.atMs,true));
        }
        io.execute(()->{
            Bitmap bmp=decodeThumb(ph.file,dp(100));
            if(bmp!=null)ui.post(()->{if(generation==token&&!isDestroyed())iv.setImageBitmap(bmp);});
        });
    }
    private void copyPhrase(int index,View rowView){
        if(index<0||index>=lines.size())return;
        String phrase=lines.get(index).trim();
        if(phrase.isEmpty())return;
        long at=offsets.get(index);
        Haptics.click(this);
        android.content.ClipboardManager cm=getSystemService(android.content.ClipboardManager.class);
        if(cm==null){toast(tr("Буфер обмена недоступен","Clipboard unavailable"));return;}
        cm.setPrimaryClip(ClipData.newPlainText("Umarell",phrase));
        if(rowView!=null){
            rowView.setBackground(shape(dark?0x26FFFFFF:0x16000000,12));
            ui.postDelayed(()->{if(!isDestroyed()&&rowView.isAttachedToWindow())rowView.setBackground(null);},340);
        }
        String timed="["+shortTime(at)+"] "+phrase;
        showActionBar(
                tr("Фраза скопирована","Phrase copied"),
                tr("+ Таймкод","+ Time"),
                3500,
                ()->copyText(timed,tr("Скопировано с таймкодом","Copied with timestamp")),
                null
        );
    }
    private void doubleTapSeek(int deltaSec){
        if(!prepared||player==null)return;
        Haptics.tick(this);
        int target=Math.max(0,Math.min(playDuration,player.getCurrentPosition()+deltaSec*1000));
        seek(target,false);
        int side=deltaSec<0?-1:1;
        if(seekAccSide==side&&seekBadgeHide!=null)seekAccSec+=Math.abs(deltaSec);
        else{seekAccSide=side;seekAccSec=Math.abs(deltaSec);}
        TextView badge=side<0?seekBadgeLeft:seekBadgeRight;
        TextView other=side<0?seekBadgeRight:seekBadgeLeft;
        if(other!=null){other.animate().cancel();other.setVisibility(View.GONE);}
        if(badge!=null){
            String unit=isEn?"s":" с";
            badge.setText(side<0?"« −"+seekAccSec+unit:"+"+seekAccSec+unit+" »");
            badge.animate().cancel();
            badge.setVisibility(View.VISIBLE);
            badge.setAlpha(1f);
            badge.setScaleX(0.88f);badge.setScaleY(0.88f);
            badge.animate().scaleX(1f).scaleY(1f).setDuration(140).setInterpolator(EASE).start();
        }
        if(seekBadgeHide!=null)ui.removeCallbacks(seekBadgeHide);
        seekBadgeHide=()->{
            seekBadgeHide=null;seekAccSide=0;seekAccSec=0;
            if(badge!=null)badge.animate().alpha(0f).setDuration(220).withEndAction(()->{
                if(badge.getAlpha()<0.05f)badge.setVisibility(View.GONE);
            }).start();
        };
        ui.postDelayed(seekBadgeHide,750);
    }
    private void cycleSpeed(TextView rate){
        float next=speed==1f?1.25f:speed==1.25f?1.5f:speed==1.5f?2f:1f;
        speed=next;
        prefs.edit().putFloat("play_speed",speed).apply();
        rate.setText(speedLabel(speed));
        Haptics.tick(this);
        if(prepared&&player!=null){
            try{boolean on=player.isPlaying();player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed));
                if(!on)player.pause();
            }catch(Exception e){toast(tr("Скорость недоступна","Speed control unavailable"));}
        }
    }
    private void skip(LinearLayout bar,int step){
        String desc=step<0?tr("Назад на 10 секунд","Back 10 seconds"):tr("Вперёд на 10 секунд","Forward 10 seconds");
        Runnable act=()->{if(prepared){Haptics.tick(this);seek(player.getCurrentPosition()+step*1000,false);}};
        if(material){
            // Concentric 16dp squircle matching 1x speed badge (16dp + 12dp pad = 28dp player card!)
            LinearLayout p=put(bar,col(),48,60,0);p.setGravity(CENTER);
            p.setBackground(shape(tonalBg,16));
            put(p,icon(step<0?"rwd":"fwd",18,tonalFg),18,18,0);gap(p,2);
            TextView lbl=tnum(step<0?"-10":"+10",11,tonalFg);
            lbl.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            addInline(p,lbl);
            hit(p,desc,act);
            return;
        }
        // Concept 2 Nothing thin-bordered circle (-10 / +10)
        TextView btn=put(bar,mono(step<0?"-10":"+10",11,fg),40,40,0);btn.setGravity(CENTER);
        GradientDrawable bBg=shape(Color.TRANSPARENT,20);
        bBg.setStroke(Math.max(1,dp(1)),dark?0xFF3E3E44:rule);
        btn.setBackground(bBg);
        hit(btn,desc,act);
    }
    private void release(){
        scrubbing=resumeAfterDrag=waitingForSeek=false;displayedSecond=-1;
        prepared=false;if(player!=null){player.release();player=null;}
    }
    private void toggle(){
        if(!prepared)return;
        Haptics.tick(this);
        if(player.isPlaying())player.pause();
        else{
            player.start();
            if(speed!=1f)try{player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed));}catch(Exception ignored){}
        }
        playIcon();
    }
    private void playIcon(){
        if(playControl==null)return;
        boolean on=prepared&&player.isPlaying();playControl.removeAllViews();
        if(material)playControl.setBackground(shape(primary,on?18:30));
        View ic=icon(on?"pause":"play",material?28:24,material?onPrimary:bg);
        if(!on)ic.setTranslationX(dp(1.5f));
        put(playControl,ic,36,36,0);
        playControl.setContentDescription(on?tr("Пауза","Pause"):tr("Воспроизвести","Play"));
    }
    private void previewDrag(double fraction){
        if(!scrubbing){
            scrubbing=true;
            resumeAfterDrag=prepared&&player!=null&&player.isPlaying();
            if(resumeAfterDrag)player.pause();
        }
        lastScrollTouch=SystemClock.uptimeMillis();
        // Keep decoding, transcript paging and automatic scrolling out of the drag loop.
        drawTime((int)Math.round(playDuration*fraction));
        meter.progress=(float)fraction;
        meter.invalidate();
    }
    private void commitDrag(double fraction){
        boolean resume=resumeAfterDrag&&started;
        scrubbing=resumeAfterDrag=false;
        lastScrollTouch=SystemClock.uptimeMillis();
        seek(Math.round(playDuration*fraction),resume);
    }
    private void cancelDrag(){
        boolean resume=resumeAfterDrag&&started;
        scrubbing=resumeAfterDrag=false;
        if(prepared&&player!=null){
            updatePosition(player.getCurrentPosition());
            if(resume&&!player.isPlaying())toggle();
        }else updatePosition(0);
    }
    private void seek(long ms,boolean play){
        if(playControl==null)return;
        int target=(int)Math.max(0,Math.min(ms,playDuration));
        if(!prepared){pendingSeekMs=target;pendingSeekPlay=play;updatePosition(target);return;}
        waitingForSeek=true;
        player.seekTo(target,MediaPlayer.SEEK_CLOSEST);
        if(play&&!player.isPlaying())toggle();
        updatePosition(target);
    }
    private void drawTime(int ms){
        if(ms/1000==displayedSecond)return;
        displayedSecond=ms/1000;
        position.setText(shortTime(ms));
    }
    private void updatePosition(int ms){
        if(position==null||meter==null)return;
        drawTime(ms);meter.progress=Math.max(0f,Math.min(1f,(float)ms/Math.max(1,playDuration)));meter.invalidate();
        highlightPosition(ms,true);
    }
    private void highlightPosition(int ms,boolean allowPageSwitch){
        if(offsets.isEmpty()||playControl==null)return;
        int idx=Collections.binarySearch(offsets,(long)ms);if(idx<0)idx=-idx-2;
        int abs=Math.max(0,Math.min(offsets.size()-1,idx));
        boolean pageChanged=allowPageSwitch&&(abs<cueStart||abs>=cueStart+PAGE_SIZE);
        if(pageChanged){
            drawCues((abs/PAGE_SIZE)*PAGE_SIZE,false);
        }
        int rel=abs-cueStart;
        if(!pageChanged&&rel==currentLine)return;
        if(currentLine>=0&&currentLine<cues.size())for(TextView t:cues.get(currentLine))t.setTextColor(muted);
        if(rel>=0&&rel<cues.size()){
            cues.get(rel)[0].setTextColor(accentText);cues.get(rel)[1].setTextColor(fg);
            if(allowPageSwitch&&prepared&&player!=null&&player.isPlaying()
                    &&rel<cueRows.size()&&SystemClock.uptimeMillis()-lastScrollTouch>3500){
                View rowView=cueRows.get(rel);
                rowView.post(()->{
                    if(isDestroyed()||scrubbing||scroll==null||cueBox==null)return;
                    int top=cueBox.getTop()+rowView.getTop();
                    int bottom=top+rowView.getHeight();
                    int viewTop=scroll.getScrollY();
                    int viewBottom=viewTop+scroll.getHeight();
                    if(pageChanged||top<viewTop+dp(40)||bottom>viewBottom-dp(40)){
                        scroll.smoothScrollTo(0,Math.max(0,top-scroll.getHeight()/3));
                    }
                });
            }
        }
        currentLine=rel;
    }
}
