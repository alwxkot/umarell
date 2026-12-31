package org.locallecture.recorder;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;
import android.text.TextUtils;
import androidx.core.graphics.Insets;
import androidx.core.graphics.PathParser;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import static android.view.ViewGroup.LayoutParams.*;
import static android.view.Gravity.*;
import java.util.*;

abstract class Look extends Activity {
    static final int ANIM_NONE=0, ANIM_FORWARD=1, ANIM_BACK=-1, ANIM_FADE=2, ANIM_MORPH=3;
    static final String PREF_STYLE="ui_style", STYLE_MATERIAL="material", STYLE_NOTHING="nothing";
    static final PathInterpolator EASE=new PathInterpolator(0.2f,0f,0f,1f);
    int bg,card,sheet,dim,fg,muted,rule,accent,accentText,primary,onPrimary,tonalBg,tonalFg,danger;
    boolean dark,isEn,material;
    SharedPreferences prefs;
    String tr(String ru,String en){return isEn?en:ru;}
    String styleMode(){
        if(prefs==null)return STYLE_MATERIAL;
        String s=prefs.getString(PREF_STYLE,STYLE_MATERIAL);
        return STYLE_NOTHING.equals(s)?STYLE_NOTHING:STYLE_MATERIAL;
    }
    String styleLabel(){return STYLE_NOTHING.equals(styleMode())?"Nothing":"Material You";}
    FrameLayout stage,screenHost,overlayHost;
    LinearLayout root;
    ScrollView scroll;
    long lastScrollTouch;
    int insetLeft,insetRight,insetBottom;
    private int logoTapCount;
    private long lastLogoTap;
    private View shatterOverlay,shatteredLogo;
    SwipeRow openSwipeRow;
    private View actionBarView;
    View dockSlot;
    private Runnable actionBarExpire,actionBarTimer;
    private final Handler lookUi=new Handler(Looper.getMainLooper());
    final int wrap=WRAP_CONTENT,fill=MATCH_PARENT;
    int dp(float d){return Math.round(getResources().getDisplayMetrics().density*d);}
    int color(String c){return Color.parseColor("#"+c);}
    int sysColor(int resId,int fallback){
        try{return getColor(resId);}catch(Exception e){return fallback;}
    }
    int blendColor(int base,int tint,float ratio){
        int r=Math.round(Color.red(base)*(1f-ratio)+Color.red(tint)*ratio);
        int g=Math.round(Color.green(base)*(1f-ratio)+Color.green(tint)*ratio);
        int b=Math.round(Color.blue(base)*(1f-ratio)+Color.blue(tint)*ratio);
        return Color.rgb(r,g,b);
    }
    void palette(){
        dark=prefs.getBoolean("night",true);
        isEn=L10n.isEn(prefs);
        material=STYLE_MATERIAL.equals(styleMode());
        if(material){
            if(Build.VERSION.SDK_INT>=31){
                if(dark){
                    bg=sysColor(android.R.color.system_neutral1_900,color("111318"));
                    card=sysColor(android.R.color.system_neutral1_800,color("1B1F27"));
                    sheet=sysColor(android.R.color.system_neutral1_800,color("1F242D"));
                    dim=sysColor(android.R.color.system_neutral2_700,color("2B303A"));
                    fg=sysColor(android.R.color.system_neutral1_100,color("E6E8F0"));
                    muted=sysColor(android.R.color.system_neutral2_200,color("B6BCCB"));
                    rule=sysColor(android.R.color.system_neutral2_700,color("3E4452"));
                    primary=sysColor(android.R.color.system_accent1_200,color("9EC2FF"));
                    onPrimary=sysColor(android.R.color.system_accent1_800,color("082D5E"));
                    tonalBg=sysColor(android.R.color.system_accent2_700,color("2C3547"));
                    tonalFg=sysColor(android.R.color.system_accent2_100,color("DCE5FB"));
                    card=blendColor(card,primary,0.055f);
                    sheet=blendColor(sheet,primary,0.055f);
                    danger=color("EA4E47");
                }else{
                    bg=sysColor(android.R.color.system_neutral1_10,color("F8F9FF"));
                    card=sysColor(android.R.color.system_neutral1_50,color("ECEFF8"));
                    sheet=sysColor(android.R.color.system_neutral1_10,color("F2F5FC"));
                    dim=sysColor(android.R.color.system_neutral2_100,color("DFE3EE"));
                    fg=sysColor(android.R.color.system_neutral1_900,color("181B22"));
                    muted=sysColor(android.R.color.system_neutral2_700,color("474B56"));
                    rule=sysColor(android.R.color.system_neutral2_200,color("C2C7D4"));
                    primary=sysColor(android.R.color.system_accent1_600,color("2A5AB8"));
                    onPrimary=Color.WHITE;
                    tonalBg=sysColor(android.R.color.system_accent2_100,color("D8E2FF"));
                    tonalFg=sysColor(android.R.color.system_accent2_900,color("131C2B"));
                    danger=color("DC362E");
                }
            }else{
                if(dark){
                    bg=color("111318");card=color("1B1F27");sheet=color("1F242D");dim=color("2B303A");
                    fg=color("E6E8F0");muted=color("B6BCCB");rule=color("3E4452");
                    primary=color("9EC2FF");onPrimary=color("082D5E");
                    tonalBg=color("2C3547");tonalFg=color("DCE5FB");danger=color("EA4E47");
                }else{
                    bg=color("F8F9FF");card=color("ECEFF8");sheet=color("F2F5FC");dim=color("DFE3EE");
                    fg=color("181B22");muted=color("474B56");rule=color("C2C7D4");
                    primary=color("2A5AB8");onPrimary=Color.WHITE;
                    tonalBg=color("D8E2FF");tonalFg=color("131C2B");danger=color("DC362E");
                }
            }
            accent=primary;
            accentText=primary;
        }else{
            // Authentic Nothing OS 3.0 Concept 1 matte graphite hierarchy (NO harsh dark-mode strokes!)
            bg=color(dark?"000000":"F3F3F0");
            card=color(dark?"1A1A1C":"FFFFFF");
            sheet=color(dark?"1C1C1F":"FFFFFF");
            dim=color(dark?"2B2B2D":"E4E4E0");
            fg=color(dark?"FFFFFF":"0C0C0E");
            muted=color(dark?"8A8A90":"68686E");
            rule=color(dark?"242428":"E6E6E2");
            accent=color("D71921");
            accentText=color(dark?"FF3B30":"C4161D");
            danger=color("D71921");
            primary=fg;
            onPrimary=bg;
            tonalBg=color(dark?"1E1E20":"E8E8E4");
            tonalFg=fg;
        }
        Window w=getWindow();
        w.setStatusBarColor(bg);w.setNavigationBarColor(bg);
        if(stage!=null)stage.setBackgroundColor(bg);
        WindowInsetsControllerCompat ctrl=WindowCompat.getInsetsController(w,w.getDecorView());
        if(ctrl!=null){ctrl.setAppearanceLightStatusBars(!dark);ctrl.setAppearanceLightNavigationBars(!dark);}
    }
    void ensureStage(){
        if(stage!=null)return;
        stage=new FrameLayout(this);
        stage.setBackgroundColor(bg);
        screenHost=new FrameLayout(this);
        overlayHost=new FrameLayout(this);
        stage.addView(screenHost,new FrameLayout.LayoutParams(fill,fill));
        stage.addView(overlayHost,new FrameLayout.LayoutParams(fill,fill));
        ViewCompat.setOnApplyWindowInsetsListener(stage,(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            insetLeft=bars.left;insetRight=bars.right;insetBottom=bars.bottom;
            applyCurrentInsets();
            return insets;
        });
        setContentView(stage);
        ViewCompat.requestApplyInsets(stage);
    }
    void applyCurrentInsets(){
        if(scroll==null||root==null)return;
        int widthDp=getResources().getConfiguration().screenWidthDp;
        int sidePad=widthDp>=580?Math.max(20,(widthDp-520)/2):20;
        scroll.setPadding(insetLeft,0,insetRight,0);
        root.setPadding(dp(sidePad),0,dp(sidePad),dp(14)+insetBottom);
    }
    void base(){base(ANIM_NONE);}
    void base(int anim){
        cleanupEasterEgg();
        openSwipeRow=null;
        dockSlot=null;
        palette();
        ensureStage();
        View prev=scroll;
        for(int i=screenHost.getChildCount()-1;i>=0;i--){
            View child=screenHost.getChildAt(i);
            if(child!=prev){child.animate().cancel();screenHost.removeViewAt(i);}
        }
        ScrollView next=new ScrollView(this){
            private float downY;
            private final int scrollSlop=ViewConfiguration.get(Look.this).getScaledTouchSlop();
            @Override public boolean onInterceptTouchEvent(MotionEvent e){
                int act=e.getActionMasked();
                if(act==MotionEvent.ACTION_DOWN){
                    lastScrollTouch=SystemClock.uptimeMillis();
                    downY=e.getY();
                }else if(act==MotionEvent.ACTION_MOVE){
                    lastScrollTouch=SystemClock.uptimeMillis();
                    if(openSwipeRow!=null&&Math.abs(e.getY()-downY)>scrollSlop)closeOpenSwipeRow(true);
                }
                return super.onInterceptTouchEvent(e);
            }
        };
        next.setFillViewport(true);next.setVerticalScrollBarEnabled(false);
        next.setBackgroundColor(bg);
        scroll=next;
        root=col();
        next.addView(root,new ScrollView.LayoutParams(fill,wrap));
        applyCurrentInsets();
        screenHost.addView(next,new FrameLayout.LayoutParams(fill,fill));
        if(prev==null||anim==ANIM_NONE||anim==ANIM_MORPH){
            if(prev!=null){prev.animate().cancel();screenHost.removeView(prev);}
            return;
        }
        prev.animate().cancel();
        prev.setClickable(false);
        float w=screenHost.getWidth()>0?screenHost.getWidth():getResources().getDisplayMetrics().widthPixels;
        if(anim==ANIM_FADE){
            next.setAlpha(0f);
            next.animate().alpha(1f).setDuration(180).setInterpolator(EASE).start();
            prev.animate().alpha(0f).setDuration(180).setInterpolator(EASE)
                    .withEndAction(()->screenHost.removeView(prev)).start();
        }else{
            boolean forward=anim==ANIM_FORWARD;
            next.setTranslationX(forward?w*0.18f:-w*0.14f);
            next.setAlpha(0f);
            next.animate().translationX(0f).alpha(1f).setDuration(240).setInterpolator(EASE).start();
            prev.animate().translationX(forward?-w*0.08f:w*0.18f).alpha(0f).setDuration(220).setInterpolator(EASE)
                    .withEndAction(()->screenHost.removeView(prev)).start();
        }
    }
    LinearLayout col(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    LinearLayout row(){LinearLayout v=new LinearLayout(this);v.setGravity(CENTER_VERTICAL);return v;}
    void pad(View v,int l,int t,int r,int b){v.setPadding(dp(l),dp(t),dp(r),dp(b));}
    <T extends View>T put(LinearLayout p,T child,int w,int h,float weight){
        p.addView(child,new LinearLayout.LayoutParams(w<0?w:dp(w),h<0?h:dp(h),weight));return child;
    }
    <T extends View>T add(LinearLayout p,T child){return put(p,child,fill,wrap,0);}
    void gap(LinearLayout p,int size){put(p,new Space(this),size,size,0);}
    void spring(LinearLayout p){put(p,new Space(this),0,0,1);}
    View line(LinearLayout p){
        View l=new View(this);l.setBackgroundColor(rule);
        p.addView(l,new LinearLayout.LayoutParams(fill,Math.max(1,dp(.65f))));return l;
    }
    GradientDrawable shape(int color,float radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    GradientDrawable shapeRadii(int color,float topR,float bottomR){
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);
        float t=dp(topR), b=dp(bottomR);
        d.setCornerRadii(new float[]{t,t,t,t,b,b,b,b});
        return d;
    }
    GradientDrawable segmentedBg(int idx,int total,int fillCol){
        if(total<=1)return shape(fillCol,22);
        if(idx==0)return shapeRadii(fillCol,22,6);
        if(idx==total-1)return shapeRadii(fillCol,6,22);
        return shape(fillCol,6);
    }
    TextView text(String content,float size,int ink){
        TextView t=new TextView(this);t.setTextColor(ink);t.setTextSize(size);t.setText(content);
        t.setGravity(CENTER_VERTICAL);t.setIncludeFontPadding(false);t.setLetterSpacing(-.015f);
        t.setLineSpacing(0,1.1f);return t;
    }
    void single(TextView v){v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);v.setHorizontallyScrolling(false);}
    TextView mono(String s,float size,int ink){
        TextView t=text(s,size,ink);t.setTypeface(Typeface.MONOSPACE);t.setLetterSpacing(.0f);return t;
    }
    TextView tnum(String s,float size,int ink){
        TextView t=text(s,size,ink);t.setFontFeatureSettings("tnum");t.setLetterSpacing(.0f);return t;
    }
    <T extends View>T hit(T v,String label,Runnable act){
        if(label!=null)v.setContentDescription(label);
        v.setOnClickListener(x->act.run());v.setFocusable(true);
        v.setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf(dark?0x30ffffff:0x20000000),
                null,shape(Color.WHITE,22)));
        return v;
    }
    String path(String k){
        switch(k){
            case "search":return "M17 10.4A6.7 6.7 0 1 1 3.6 10.4A6.7 6.7 0 1 1 17 10.4M15.5 15.5L21 21";
            case "down":return "M6 9L12 15 18 9";
            case "back":return "M20 12H4M11 5L4 12 11 19";
            case "next":return "M9 6L15 12 9 18";
            case "close":return "M6 6L18 18M6 18L18 6";
            case "check":return "M4 12L9 17 20 6";
            case "folder":return "M3 8V6.5a2 2 0 0 1 2-2h4l2.5 2.6H19a2 2 0 0 1 2 2v8.4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8ZM3 10h18";
            case "globe":return "M21 12a9 9 0 1 0-18 0a9 9 0 1 0 18 0M16 12a4 9 0 1 0-8 0a4 9 0 1 0 8 0M3 12H21";
            case "layers":return "M12 3L22 8 12 13 2 8ZM2 12L12 17 22 12M2 16L12 21 22 16";
            case "import":return "M12 3v12m-5-5 5 5 5-5M3 15v3a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-3";
            case "play":return "M6.5 4.8Q6.5 2.8 8.5 3.9L20.1 11q1.6 1 0 2L8.5 20.1q-2 1.1-2-.9Z";
            case "pause":return "M6 4H10V20H6ZM14 4H18V20H14Z";
            case "clock":return "M21 12a9 9 0 1 0-18 0a9 9 0 1 0 18 0M12 6.5V12L16 15";
            case "voice":return "M3 10v4m4.5-8v12M12 3v18m4.5-13v8m4.5-6v4";
            case "mark":return "M5 4a1 1 0 0 1 1-1h12a1 1 0 0 1 1 1v17l-7-4.9L5 21Z";
            case "left":return "M4 9L5 3M4 9L10 8M4 9a9 9 0 1 1-.2 6";
            case "right":return "M20 9L19 3M20 9L14 8M20 9a9 9 0 1 0 .2 6";
            case "moon":return "M20.9 14.2A9.1 9.1 0 0 1 9.8 3.1a9.1 9.1 0 1 0 11.1 11.1Z";
            case "text":return "M6 3H4v18h16V8l-5-5H6Zm8 0v6h6M8 13h8m-8 4h6";
            case "attach":return "M20 11L11 20a5.6 5.6 0 0 1-8-8L13 2a4 4 0 0 1 6 6L9 18a2.1 2.1 0 1 1-3-3L15 6";
            case "share":return "M8.5 12a2.5 2.5 0 1 0-5 0a2.5 2.5 0 1 0 5 0M20.5 5a2.5 2.5 0 1 0-5 0a2.5 2.5 0 1 0 5 0M20.5 19a2.5 2.5 0 1 0-5 0a2.5 2.5 0 1 0 5 0M8 10.7L15.7 6.3M8 13.3L15.7 17.7";
            case "edit":return "M15 4L20 9M3 21L8 20 21 7 17 3 4 16ZM13 21H21";
            case "more":return "M4 12h1m6.5 0h1m6.5 0h1";
            case "more_vert":return "M12 5v1m0 5.5v1m0 5.5v1";
            case "camera":return "M4 8a2 2 0 0 1 2-2h2.2l1.3-2h5l1.3 2H18a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2ZM15.5 13a3.5 3.5 0 1 0-7 0a3.5 3.5 0 1 0 7 0";
            case "flip":return "M17 2l4 4-4 4M3 11V9a4 4 0 0 1 4-4h14M7 22l-4-4 4-4M21 13v2a4 4 0 0 1-4 4H3";
            case "torch":return "M8 2h8l-1.5 6v12a2 2 0 0 1-2 2h-1a2 2 0 0 1-2-2V8ZM8 6h8M12 11v3";
            case "plus":return "M12 4v16M4 12h16";
            case "copy":return "M9 9H19a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2ZM5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1";
            case "bolt":return "M13 2L4.5 13.5H11.5L10.5 22L19.5 10.5H12.5Z";
            case "bolt_off":return "M13 2L9.5 6.8M14.8 10.5H19.5L14.5 17M10.5 22L11.5 13.5H4.5L7.6 9.3M3 3L21 21";
            case "trash":return "M3 6H21M9 6V3H15V6M5 6L6 21H18L19 6M10 10V17M14 10V17";
            case "vibrate":return "M8 5h8a1.5 1.5 0 0 1 1.5 1.5v11A1.5 1.5 0 0 1 16 19H8a1.5 1.5 0 0 1-1.5-1.5v-11A1.5 1.5 0 0 1 8 5ZM3 9v6M21 9v6";
            case "volume":return "M11 5L6 9H3v6h3l5 4ZM15.5 8.5a5 5 0 0 1 0 7M18.5 6a8.5 8.5 0 0 1 0 12";
            case "mic":return "M12 2a3 3 0 0 1 3 3v6a3 3 0 0 1-6 0V5a3 3 0 0 1 3-3ZM19 10v1a7 7 0 0 1-14 0v-1M12 18v4M8 22h8";
            case "palette":return "M12 3a9 9 0 0 0 0 18h1.5a2 2 0 0 0 1.4-3.4a1.8 1.8 0 0 1 1.3-3.1H17a4 4 0 0 0 4-4A8.5 8.5 0 0 0 12 3ZM7.5 10.5h.01M10.5 7.5h.01M14.5 7.5h.01M17 10.5h.01";
            case "rwd":return "M11 6L4 12L11 18ZM20 6L13 12L20 18Z";
            case "fwd":return "M13 6L20 12L13 18ZM4 6L11 12L4 18Z";
            case "flag":return "M6 3v18M6 4h11l-2.5 4.5L17 13H6";
            case "archive_box":return "M3 5h18v4H3ZM5 9v10a1.5 1.5 0 0 0 1.5 1.5h11A1.5 1.5 0 0 0 19 19V9M10 13h4";
            case "app_icon":return "M4 6.5A2.5 2.5 0 0 1 6.5 4h2A2.5 2.5 0 0 1 11 6.5v2A2.5 2.5 0 0 1 8.5 11h-2A2.5 2.5 0 0 1 4 8.5ZM13 6.5A2.5 2.5 0 0 1 15.5 4h2A2.5 2.5 0 0 1 20 6.5v2A2.5 2.5 0 0 1 17.5 11h-2A2.5 2.5 0 0 1 13 8.5ZM4 15.5A2.5 2.5 0 0 1 6.5 13h2A2.5 2.5 0 0 1 11 15.5v2A2.5 2.5 0 0 1 8.5 20h-2A2.5 2.5 0 0 1 4 17.5ZM13 15.5A2.5 2.5 0 0 1 15.5 13h2A2.5 2.5 0 0 1 20 15.5v2A2.5 2.5 0 0 1 17.5 20h-2A2.5 2.5 0 0 1 13 17.5Z";
            default:return "";
        }
    }
    private static Path gear(){
        // Eight identical rounded teeth on a square 24-unit grid.
        Path outline=new Path();
        Matrix turn=new Matrix();
        float[] tooth={-2.95f,-7.32f, -2.02f,-7.68f, -1.68f,-9.19f, -1.5f,-10,
                -.75f,-10, .75f,-10, 1.5f,-10, 1.68f,-9.19f, 2.02f,-7.68f, 2.95f,-7.32f};
        float[] t=new float[tooth.length];
        for(int i=0;i<8;i++){
            turn.setRotate(i*45f);
            turn.postTranslate(12,12);
            turn.mapPoints(t,tooth);
            if(i==0)outline.moveTo(t[0],t[1]);else outline.lineTo(t[0],t[1]);
            outline.quadTo(t[2],t[3],t[4],t[5]);
            outline.quadTo(t[6],t[7],t[8],t[9]);
            outline.lineTo(t[10],t[11]);
            outline.quadTo(t[12],t[13],t[14],t[15]);
            outline.quadTo(t[16],t[17],t[18],t[19]);
        }
        outline.close();
        outline.addCircle(12,12,3.35f,Path.Direction.CW);
        return outline;
    }
    View icon(String k,int size,int ink){
        if(!material&&(k.equals("next")||k.equals("down"))){
            final boolean down=k.equals("down");
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(ink);p.setStyle(Paint.Style.FILL);
            return new View(this){
                protected void onDraw(Canvas c){
                    float scale=dp(size)/24f;
                    c.translate((getWidth()-dp(size))/2f,(getHeight()-dp(size))/2f);
                    c.scale(scale,scale);
                    float[][] pts=down
                            ?new float[][]{{6.2f,9.4f},{9.1f,12.2f},{12f,15f},{14.9f,12.2f},{17.8f,9.4f}}
                            :new float[][]{{9.4f,6.2f},{12.2f,9.1f},{15f,12f},{12.2f,14.9f},{9.4f,17.8f}};
                    for(float[] pt:pts)c.drawCircle(pt[0],pt[1],1.25f,p);
                }
            };
        }
        Path path=k.equals("gear")?gear():PathParser.createPathFromPathData(path(k));
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(ink);p.setStrokeWidth(k.equals("more")||k.equals("more_vert")?3:(material?1.8f:1.55f));
        p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
        p.setStyle(k.equals("play")||k.equals("pause")||k.equals("rwd")||k.equals("fwd")?Paint.Style.FILL:Paint.Style.STROKE);
        return new View(this){
            protected void onDraw(Canvas c){
                float scale=dp(size)/24f;
                c.translate((getWidth()-dp(size))/2f,(getHeight()-dp(size))/2f);
                c.scale(scale,scale);c.drawPath(path,p);
            }
        };
    }
    View togglePill(boolean on){
        final boolean isMat=material;
        return new View(this){
            final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            final RectF r=new RectF();
            protected void onDraw(Canvas c){
                float w=getWidth(), h=getHeight();
                float rad=h*0.5f;
                if(isMat){
                    // Canonical Material 3 Switch (primary track + large thumb with check when ON)
                    if(on){
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(primary);
                        r.set(0,0,w,h);
                        c.drawRoundRect(r,rad,rad,p);
                        float cx=w-rad, tr=rad-dp(2.6f);
                        p.setColor(onPrimary);
                        c.drawCircle(cx,rad,tr,p);
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(dp(1.8f));
                        p.setStrokeCap(Paint.Cap.ROUND);
                        p.setStrokeJoin(Paint.Join.ROUND);
                        p.setColor(primary);
                        c.drawLine(cx-dp(4.2f),rad+dp(0.3f),cx-dp(1.2f),rad+dp(3.2f),p);
                        c.drawLine(cx-dp(1.2f),rad+dp(3.2f),cx+dp(4.3f),rad-dp(2.8f),p);
                    }else{
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(dim);
                        r.set(0,0,w,h);
                        c.drawRoundRect(r,rad,rad,p);
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(dp(1.7f));
                        p.setColor(muted);
                        r.set(dp(0.9f),dp(0.9f),w-dp(0.9f),h-dp(0.9f));
                        c.drawRoundRect(r,rad,rad,p);
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(muted);
                        c.drawCircle(rad,rad,rad-dp(5.8f),p);
                    }
                    return;
                }
                // Nothing X monochrome inverted capsule toggle
                if(on){
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(fg);
                    r.set(0,0,w,h);
                    c.drawRoundRect(r,rad,rad,p);
                    p.setColor(bg);
                    c.drawCircle(w-rad,rad,rad-dp(3.5f),p);
                }else{
                    // Authentic Nothing Concept 2 OFF toggle: crisp pure white thumb on soft gray track
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(dark?0xFF2E2E33:0xFFD4D4D4);
                    r.set(0,0,w,h);
                    c.drawRoundRect(r,rad,rad,p);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(Color.WHITE);
                    c.drawCircle(rad,rad,rad-dp(3.0f),p);
                }
            }
        };
    }
    View action(LinearLayout parent,String k,String desc,Runnable run){
        if(k.equals("gear"))return put(parent,hit(icon(k,24,fg),desc,run),48,48,0);
        return put(parent,hit(icon(k,22,fg),desc,run),44,46,0);
    }
    // Authentic compact 6-row Ndot dot-matrix wordmark (Concept 1): chunky dense dots, compact ll (+1 dot ascender) + red base dots
    private static final int LOGO_ROWS=6;
    private static final int[] LOGO_WIDTHS={4,5,4,4,4,1,1};
    private static final int[][] LOGO_LETTERS={
        {0, 9, 9, 9, 9, 7}, // u (4x5)
        {0,26,21,21,21,21}, // m (5x5)
        {0, 6, 1, 7, 9, 7}, // a (4x5)
        {0,11,12, 8, 8, 8}, // r (4x5)
        {0, 6, 9,15, 8, 7}, // e (4x5)
        {1, 1, 1, 1, 1, 1}, // l (1x6)
        {1, 1, 1, 1, 1, 1}  // l (1x6)
    };
    View logo(){
        if(material){
            TextView tv=text("Umarell",27,fg);
            tv.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
            tv.setLetterSpacing(-0.025f);
            tv.setClickable(true);
            tv.setOnClickListener(view->onLogoTap(view));
            return tv;
        }
        View v=new View(this){
            final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            protected void onDraw(Canvas c){
                float u=Math.min(getWidth()/28.8f,getHeight()/6.2f);
                float left=u*.42f;
                float r=u*.435f;
                for(int l=0;l<LOGO_LETTERS.length;l++){
                    for(int y=0;y<LOGO_ROWS;y++)for(int x=0;x<LOGO_WIDTHS[l];x++)
                        if((LOGO_LETTERS[l][y]&(1<<(LOGO_WIDTHS[l]-1-x)))!=0){
                            boolean isRed=(l>=5&&y==LOGO_ROWS-1);
                            float cx=left+x*u, cy=getHeight()/2f+(y-2.5f)*u;
                            if(dark){
                                p.setColor(isRed?0x40D71921:0x22FFFFFF);
                                c.drawCircle(cx,cy,r*1.38f,p);
                            }
                            p.setColor(isRed?accent:(dark?0xFFF4F4F6:fg));
                            c.drawCircle(cx,cy,r,p);
                        }
                    left+=(LOGO_WIDTHS[l]+1)*u;
                }
            }
        };
        v.setClickable(true);
        v.setOnClickListener(view->onLogoTap(view));
        return v;
    }
    private void onLogoTap(View logoView){
        if(shatterOverlay!=null)return;
        long now=SystemClock.uptimeMillis();
        if(now-lastLogoTap>1600)logoTapCount=0;
        lastLogoTap=now;
        logoTapCount++;
        if(logoTapCount>=7){
            logoTapCount=0;
            shatterLogo(logoView);
            return;
        }
        if(logoTapCount>=3){
            float amp=dp(logoTapCount>=5?4:2);
            logoView.animate().cancel();
            logoView.animate().translationX(amp).setDuration(36).withEndAction(()->
                    logoView.animate().translationX(-amp).setDuration(42).withEndAction(()->
                            logoView.animate().translationX(0f).setDuration(40).start()).start()).start();
            if(logoTapCount>=5)Haptics.tick(this);
        }
    }
    void cleanupEasterEgg(){
        if(shatteredLogo!=null){shatteredLogo.setAlpha(1f);shatteredLogo=null;}
        if(shatterOverlay!=null&&overlayHost!=null){
            overlayHost.removeView(shatterOverlay);
        }
        shatterOverlay=null;
    }
    private static final class LogoPiece{
        float homeX,homeY,r,x,y,vx,vy,startX,startY,arcX,arcY,bounce,delay,rot,vrot,startRot;
        boolean red;
        String ch;
        int col;
    }
    private void shatterLogo(View logoView){
        if(overlayHost==null||logoView.getWidth()<=0||logoView.getHeight()<=0)return;
        if(material){shatterLogoLetters(logoView);return;}
        cleanupEasterEgg();
        Haptics.heavy(this);
        int[] hostLoc=new int[2], logoLoc=new int[2];
        overlayHost.getLocationInWindow(hostLoc);
        logoView.getLocationInWindow(logoLoc);
        float ox=logoLoc[0]-hostLoc[0];
        float oy=logoLoc[1]-hostLoc[1];
        float w=logoView.getWidth(), h=logoView.getHeight();
        float u=Math.min(w/28.8f,h/6.2f);
        float left=u*.42f;
        float cx=ox+w*0.5f, cy=oy+h*0.5f;
        float density=getResources().getDisplayMetrics().density;
        Random rng=new Random();
        ArrayList<LogoPiece> dots=new ArrayList<>(120);
        for(int l=0;l<LOGO_LETTERS.length;l++){
            for(int y=0;y<LOGO_ROWS;y++)for(int x=0;x<LOGO_WIDTHS[l];x++){
                if((LOGO_LETTERS[l][y]&(1<<(LOGO_WIDTHS[l]-1-x)))==0)continue;
                LogoPiece d=new LogoPiece();
                d.homeX=ox+left+x*u;
                d.homeY=oy+h/2f+(y-2.5f)*u;
                d.r=u*.435f;
                d.x=d.homeX; d.y=d.homeY;
                float dx=d.homeX-cx, dy=d.homeY-cy;
                float dist=(float)Math.hypot(dx,dy)+1f;
                float angle=(float)(Math.atan2(dy,dx)+(rng.nextFloat()-0.5f)*1.3f);
                float burst=(180f+rng.nextFloat()*480f)*density;
                d.vx=(float)Math.cos(angle)*burst+(dx/dist)*120f*density+(rng.nextFloat()-0.5f)*220f*density;
                d.vy=(float)Math.sin(angle)*burst-(90f+rng.nextFloat()*240f)*density;
                d.bounce=0.52f+rng.nextFloat()*0.24f;
                d.delay=(l/(float)(LOGO_LETTERS.length-1))*0.34f+rng.nextFloat()*0.12f;
                d.red=(l>=5&&y==LOGO_ROWS-1);
                dots.add(d);
            }
            left+=(LOGO_WIDTHS[l]+1)*u;
        }
        shatteredLogo=logoView;
        logoView.setAlpha(0f);
        final int baseColor=fg, redColor=accent;
        final float gravity=1420f*density;
        final long startNs=System.nanoTime();
        View fx=new View(this){
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            long prevNs=startNs;
            boolean capturedGather;
            boolean finished;
            final Runnable frame=new Runnable(){
                @Override public void run(){
                    if(finished||shatterOverlay!=thisView())return;
                    long nowNs=System.nanoTime();
                    float dt=Math.min(0.033f,Math.max(0.001f,(nowNs-prevNs)/1e9f));
                    prevNs=nowNs;
                    float elapsed=(nowNs-startNs)/1e9f;
                    float sw=getWidth()>0?getWidth():getResources().getDisplayMetrics().widthPixels;
                    float sh=getHeight()>0?getHeight():getResources().getDisplayMetrics().heightPixels;
                    float floor=sh-insetBottom;
                    if(elapsed<2.55f){
                        for(LogoPiece d:dots){
                            d.vy+=gravity*dt;
                            d.x+=d.vx*dt;
                            d.y+=d.vy*dt;
                            d.vx*=0.996f;
                            if(d.x<d.r){d.x=d.r;d.vx=Math.abs(d.vx)*d.bounce;}
                            else if(d.x>sw-d.r){d.x=sw-d.r;d.vx=-Math.abs(d.vx)*d.bounce;}
                            if(d.y<d.r){d.y=d.r;d.vy=Math.abs(d.vy)*d.bounce;}
                            else if(d.y>floor-d.r){
                                d.y=floor-d.r;
                                d.vy=-Math.abs(d.vy)*d.bounce;
                                d.vx*=0.84f;
                                if(Math.abs(d.vy)<35f*density)d.vy=0f;
                            }
                        }
                    }else{
                        if(!capturedGather){
                            capturedGather=true;
                            for(LogoPiece d:dots){
                                d.startX=d.x; d.startY=d.y;
                                d.arcX=(d.startX+d.homeX)*0.5f+(rng.nextFloat()-0.5f)*90f*density;
                                d.arcY=Math.min(d.startY,d.homeY)-(25f+rng.nextFloat()*70f)*density;
                            }
                        }
                        boolean allDone=true;
                        for(LogoPiece d:dots){
                            float p=(elapsed-2.55f-d.delay)/1.05f;
                            if(p<0f)p=0f;
                            if(p<1f)allDone=false;
                            else p=1f;
                            float e=p<0.5f?4f*p*p*p:1f-(float)Math.pow(-2f*p+2f,3)/2f;
                            float inv=1f-e;
                            d.x=inv*inv*d.startX+2f*inv*e*d.arcX+e*e*d.homeX;
                            d.y=inv*inv*d.startY+2f*inv*e*d.arcY+e*e*d.homeY;
                        }
                        if(allDone){
                            finished=true;
                            cleanupEasterEgg();
                            return;
                        }
                    }
                    invalidate();
                    postOnAnimation(this);
                }
            };
            private View thisView(){return this;}
            @Override protected void onAttachedToWindow(){
                super.onAttachedToWindow();
                postOnAnimation(frame);
            }
            @Override protected void onDetachedFromWindow(){
                finished=true;
                removeCallbacks(frame);
                super.onDetachedFromWindow();
            }
            @Override protected void onDraw(Canvas c){
                for(LogoPiece d:dots){
                    paint.setColor(d.red?redColor:baseColor);
                    c.drawCircle(d.x,d.y,d.r,paint);
                }
            }
        };
        fx.setClickable(false);
        fx.setFocusable(false);
        shatterOverlay=fx;
        overlayHost.addView(fx,new FrameLayout.LayoutParams(fill,fill));
    }
    // Material 3 Expressive letter-shatter easter egg: splits "Umarell" into bouncing letters that reassemble!
    private void shatterLogoLetters(View logoView){
        if(!(logoView instanceof TextView)||overlayHost==null)return;
        cleanupEasterEgg();
        Haptics.heavy(this);
        TextView tv=(TextView)logoView;
        String word=tv.getText().toString();
        if(word.isEmpty())return;
        int[] hostLoc=new int[2], logoLoc=new int[2];
        overlayHost.getLocationInWindow(hostLoc);
        logoView.getLocationInWindow(logoLoc);
        float ox=logoLoc[0]-hostLoc[0]+tv.getPaddingLeft();
        float oy=logoLoc[1]-hostLoc[1];
        float density=getResources().getDisplayMetrics().density;
        Paint measure=new Paint(Paint.ANTI_ALIAS_FLAG);
        measure.setTextSize(tv.getTextSize());
        measure.setTypeface(tv.getTypeface());
        measure.setLetterSpacing(tv.getLetterSpacing());
        Paint.FontMetrics fm=measure.getFontMetrics();
        float baselineY=oy+tv.getHeight()*0.5f-(fm.ascent+fm.descent)*0.5f;
        float centerYOffset=(fm.ascent+fm.descent)*0.5f;
        float totalW=measure.measureText(word);
        float cx=ox+totalW*0.5f, cy=oy+tv.getHeight()*0.5f;
        Random rng=new Random();
        int[] accents={fg,primary,fg,danger,fg,primary,fg};
        ArrayList<LogoPiece> letters=new ArrayList<>(word.length());
        for(int i=0;i<word.length();i++){
            String ch=word.substring(i,i+1);
            float x0=measure.measureText(word,0,i);
            float cw=measure.measureText(word,0,i+1)-x0;
            LogoPiece p=new LogoPiece();
            p.ch=ch;
            p.r=Math.max(cw*0.52f,tv.getTextSize()*0.36f);
            p.homeX=ox+x0+cw*0.5f;
            p.homeY=baselineY+centerYOffset;
            p.x=p.homeX; p.y=p.homeY;
            float dx=p.homeX-cx, dy=p.homeY-cy;
            float burst=(190f+rng.nextFloat()*340f)*density;
            p.vx=(dx>=0?1f:-1f)*(80f+rng.nextFloat()*220f)*density+(rng.nextFloat()-0.5f)*160f*density;
            p.vy=-(160f+rng.nextFloat()*260f)*density+dy*0.2f;
            p.vrot=(rng.nextFloat()-0.5f)*580f;
            p.bounce=0.58f+rng.nextFloat()*0.20f;
            p.delay=(i/(float)Math.max(1,word.length()-1))*0.32f;
            p.col=accents[i%accents.length];
            letters.add(p);
        }
        shatteredLogo=logoView;
        logoView.setAlpha(0f);
        final float gravity=1480f*density;
        final long startNs=System.nanoTime();
        final int finalFg=fg;
        View fx=new View(this){
            final Paint tp=new Paint(Paint.ANTI_ALIAS_FLAG);
            {
                tp.setTextSize(tv.getTextSize());
                tp.setTypeface(tv.getTypeface());
                tp.setTextAlign(Paint.Align.CENTER);
            }
            long prevNs=startNs;
            boolean capturedGather,finished;
            final Runnable frame=new Runnable(){
                @Override public void run(){
                    if(finished||shatterOverlay!=thisView())return;
                    long nowNs=System.nanoTime();
                    float dt=Math.min(0.033f,Math.max(0.001f,(nowNs-prevNs)/1e9f));
                    prevNs=nowNs;
                    float elapsed=(nowNs-startNs)/1e9f;
                    float sw=getWidth()>0?getWidth():getResources().getDisplayMetrics().widthPixels;
                    float sh=getHeight()>0?getHeight():getResources().getDisplayMetrics().heightPixels;
                    float floor=sh-insetBottom;
                    if(elapsed<2.35f){
                        for(LogoPiece d:letters){
                            d.vy+=gravity*dt;
                            d.x+=d.vx*dt;
                            d.y+=d.vy*dt;
                            d.rot+=d.vrot*dt;
                            d.vx*=0.996f;
                            if(d.x<d.r){d.x=d.r;d.vx=Math.abs(d.vx)*d.bounce;d.vrot*=-0.8f;}
                            else if(d.x>sw-d.r){d.x=sw-d.r;d.vx=-Math.abs(d.vx)*d.bounce;d.vrot*=-0.8f;}
                            if(d.y<d.r){d.y=d.r;d.vy=Math.abs(d.vy)*d.bounce;}
                            else if(d.y>floor-d.r){
                                d.y=floor-d.r;
                                d.vy=-Math.abs(d.vy)*d.bounce;
                                d.vx*=0.84f;
                                d.vrot*=0.78f;
                                if(Math.abs(d.vy)<35f*density)d.vy=0f;
                            }
                        }
                    }else{
                        if(!capturedGather){
                            capturedGather=true;
                            for(LogoPiece d:letters){
                                d.startX=d.x; d.startY=d.y;
                                float normRot=d.rot%360f;
                                if(normRot>180f)normRot-=360f;
                                if(normRot<-180f)normRot+=360f;
                                d.startRot=normRot;
                                d.arcX=(d.startX+d.homeX)*0.5f+(rng.nextFloat()-0.5f)*80f*density;
                                d.arcY=Math.min(d.startY,d.homeY)-(30f+rng.nextFloat()*75f)*density;
                            }
                        }
                        boolean allDone=true;
                        for(LogoPiece d:letters){
                            float p=(elapsed-2.35f-d.delay)/0.95f;
                            if(p<0f)p=0f;
                            if(p<1f)allDone=false;else p=1f;
                            float e=p<0.5f?4f*p*p*p:1f-(float)Math.pow(-2f*p+2f,3)/2f;
                            float inv=1f-e;
                            d.x=inv*inv*d.startX+2f*inv*e*d.arcX+e*e*d.homeX;
                            d.y=inv*inv*d.startY+2f*inv*e*d.arcY+e*e*d.homeY;
                            d.rot=d.startRot*(1f-e);
                        }
                        if(allDone){
                            finished=true;
                            cleanupEasterEgg();
                            return;
                        }
                    }
                    invalidate();
                    postOnAnimation(this);
                }
            };
            private View thisView(){return this;}
            @Override protected void onAttachedToWindow(){super.onAttachedToWindow();postOnAnimation(frame);}
            @Override protected void onDetachedFromWindow(){finished=true;removeCallbacks(frame);super.onDetachedFromWindow();}
            @Override protected void onDraw(Canvas c){
                for(LogoPiece d:letters){
                    c.save();
                    c.translate(d.x,d.y);
                    c.rotate(d.rot);
                    tp.setColor(capturedGather?finalFg:d.col);
                    c.drawText(d.ch,0f,-centerYOffset,tp);
                    c.restore();
                }
            }
        };
        fx.setClickable(false);
        fx.setFocusable(false);
        shatterOverlay=fx;
        overlayHost.addView(fx,new FrameLayout.LayoutParams(fill,fill));
    }
    // Crisp 5x7 LED dot-matrix clock for authentic Nothing OS 3.0 Ndot display (clean open 0, Concept 1).
    private static final int[][] DOT_DIGITS={
        {0x0E,0x11,0x11,0x11,0x11,0x11,0x0E}, // 0 (clean open)
        {0x04,0x0C,0x04,0x04,0x04,0x04,0x0E}, // 1
        {0x0E,0x11,0x01,0x06,0x08,0x10,0x1F}, // 2
        {0x0E,0x11,0x01,0x06,0x01,0x11,0x0E}, // 3
        {0x02,0x06,0x0A,0x12,0x1F,0x02,0x02}, // 4
        {0x1F,0x10,0x1E,0x01,0x01,0x11,0x0E}, // 5
        {0x06,0x08,0x10,0x1E,0x11,0x11,0x0E}, // 6
        {0x1F,0x01,0x02,0x04,0x08,0x08,0x08}, // 7
        {0x0E,0x11,0x11,0x0E,0x11,0x11,0x0E}, // 8
        {0x0E,0x11,0x11,0x0F,0x01,0x02,0x0C}  // 9
    };
    final class DotClockView extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private String value="00:00:00";
        DotClockView(){super(Look.this);}
        void setTimeText(String s){
            if(s==null||s.equals(value))return;
            value=s;
            setContentDescription(s);
            invalidate();
        }
        @Override protected void onDraw(Canvas c){
            int n=value.length();
            if(n==0)return;
            float totalUnits=0;
            for(int i=0;i<n;i++)totalUnits+=(value.charAt(i)==':'?1.9f:5.1f)+(i+1<n?1.0f:0f);
            float u=Math.min((getWidth()-dp(34))/Math.max(1f,totalUnits),(getHeight()-dp(4))/7f);
            float ux=u*1.04f; // Slightly wider, squat authentic Concept 1 Ndot digits (H:W ~ 1.32)
            float totalW=0;
            for(int i=0;i<n;i++)totalW+=(value.charAt(i)==':'?1.9f:5.0f)*ux+(i+1<n?1.05f*ux:0f);
            float startX=(getWidth()-totalW)*0.5f;
            float startY=(getHeight()-7f*u)*0.5f;
            float r=u*0.43f;
            float curX=startX;
            for(int i=0;i<n;i++){
                char ch=value.charAt(i);
                if(ch==':'){
                    float cx=curX+0.95f*ux;
                    if(dark){
                        p.setColor(0x28FFFFFF);
                        c.drawCircle(cx,startY+2.0f*u,r*1.45f,p);
                        c.drawCircle(cx,startY+5.0f*u,r*1.45f,p);
                    }
                    p.setColor(fg);
                    c.drawCircle(cx,startY+2.0f*u,r,p);
                    c.drawCircle(cx,startY+5.0f*u,r,p);
                    curX+=1.9f*ux;
                }else if(ch>='0'&&ch<='9'){
                    int[] rows=DOT_DIGITS[ch-'0'];
                    for(int y=0;y<7;y++){
                        int bits=rows[y];
                        for(int x=0;x<5;x++){
                            if((bits&(1<<(4-x)))!=0){
                                float px=curX+(x+0.5f)*ux, py=startY+(y+0.5f)*u;
                                if(dark){
                                    p.setColor(0x24FFFFFF);
                                    c.drawCircle(px,py,r*1.42f,p);
                                }
                                p.setColor(fg);
                                c.drawCircle(px,py,r,p);
                            }
                        }
                    }
                    curX+=5f*ux;
                }else{
                    curX+=3f*ux;
                }
                curX+=1.05f*ux;
            }
        }
    }
    // Google Android 16 Material 3 Expressive animated wavy linear progress indicator!
    final class WavyProgressView extends View {
        private final Paint trackP=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint waveP=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path wavePath=new Path();
        private boolean indeterminate=true;
        private int progressPct;
        private float phase;
        private long lastNs;
        private final Runnable animTick=new Runnable(){
            @Override public void run(){
                if(!isAttachedToWindow()||getVisibility()!=View.VISIBLE)return;
                long now=System.nanoTime();
                float dt=lastNs>0?Math.min(0.05f,(now-lastNs)/1e9f):0.016f;
                lastNs=now;
                phase=(phase+dt*4.6f)%(float)(Math.PI*200);
                invalidate();
                postOnAnimation(this);
            }
        };
        WavyProgressView(){
            super(Look.this);
            trackP.setStyle(Paint.Style.STROKE);
            trackP.setStrokeCap(Paint.Cap.ROUND);
            waveP.setStyle(Paint.Style.STROKE);
            waveP.setStrokeCap(Paint.Cap.ROUND);
            waveP.setStrokeJoin(Paint.Join.ROUND);
        }
        void setIndeterminate(boolean ind){
            if(indeterminate==ind)return;
            indeterminate=ind;
            invalidate();
        }
        void setProgress(int pct){
            int cl=Math.max(0,Math.min(100,pct));
            if(progressPct==cl)return;
            progressPct=cl;
            invalidate();
        }
        @Override protected void onAttachedToWindow(){
            super.onAttachedToWindow();
            lastNs=System.nanoTime();
            postOnAnimation(animTick);
        }
        @Override protected void onVisibilityChanged(View changedView,int visibility){
            super.onVisibilityChanged(changedView,visibility);
            removeCallbacks(animTick);
            if(visibility==View.VISIBLE&&isAttachedToWindow()){
                lastNs=System.nanoTime();
                postOnAnimation(animTick);
            }
        }
        @Override protected void onDetachedFromWindow(){
            removeCallbacks(animTick);
            super.onDetachedFromWindow();
        }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(), h=getHeight();
            if(w<=0||h<=0)return;
            float stroke=dp(3.0f);
            float padX=stroke;
            float cy=h*0.5f;
            float usable=Math.max(1f,w-padX*2f);
            float amp=Math.min(dp(3.8f),(h-stroke*2f)*0.45f);
            float waveLen=dp(20f);
            trackP.setStrokeWidth(stroke);
            trackP.setColor((rule&0x00FFFFFF)|0x88000000);
            waveP.setStrokeWidth(stroke);
            waveP.setColor(material?primary:accent);
            if(!material){
                // Crisp straight minimal progress line for Nothing style
                c.drawLine(padX,cy,w-padX,cy,trackP);
                float sx=indeterminate?(padX+((phase*0.18f)%1f)*usable*0.65f):padX;
                float ex=indeterminate?Math.min(w-padX,sx+usable*0.35f):(padX+usable*(progressPct/100f));
                c.drawLine(sx,cy,Math.max(sx+stroke,ex),cy,waveP);
                return;
            }
            float startX, endX;
            if(indeterminate){
                float cycle=(phase*0.14f)%1f;
                float segW=usable*0.46f;
                startX=padX+cycle*(usable-segW);
                endX=startX+segW;
            }else{
                startX=padX;
                endX=padX+usable*(progressPct/100f);
            }
            // Inactive straight track on the right (or full background for indeterminate)
            if(indeterminate){
                c.drawLine(padX,cy,w-padX,cy,trackP);
            }else if(endX+dp(5)<w-padX){
                c.drawLine(endX+dp(5),cy,w-padX,cy,trackP);
            }
            if(endX-startX>dp(2)){
                wavePath.reset();
                float step=dp(2.2f);
                boolean first=true;
                for(float x=startX;x<=endX;x+=step){
                    float y=cy+(float)Math.sin(((x-padX)/waveLen)*Math.PI*2.0-phase)*amp;
                    if(first){wavePath.moveTo(x,y);first=false;}
                    else wavePath.lineTo(x,y);
                }
                float ey=cy+(float)Math.sin(((endX-padX)/waveLen)*Math.PI*2.0-phase)*amp;
                wavePath.lineTo(endX,ey);
                c.drawPath(wavePath,waveP);
            }
        }
    }
    // Minimalist retro dual cassette reels for Nothing Concept 1 hero card (authentic sprocket-ring cutouts).
    final class CassetteReelsView extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private float angle=30f;
        private boolean spinning;
        private long lastNs;
        private final Runnable spinTick=new Runnable(){
            @Override public void run(){
                if(!spinning)return;
                long now=System.nanoTime();
                float dt=lastNs>0?Math.min(0.05f,(now-lastNs)/1e9f):0.016f;
                lastNs=now;
                angle=(angle+56f*dt)%360f;
                invalidate();
                postOnAnimation(this);
            }
        };
        CassetteReelsView(){super(Look.this);}
        void setSpinning(boolean active){
            if(spinning==active)return;
            spinning=active;
            removeCallbacks(spinTick);
            if(active){lastNs=System.nanoTime();postOnAnimation(spinTick);}
        }
        @Override protected void onDetachedFromWindow(){
            spinning=false;removeCallbacks(spinTick);super.onDetachedFromWindow();
        }
        private final RectF winRect=new RectF();
        private void drawReel(Canvas c,float cx,float cy,float outerR){
            // Authentic Concept 1 cassette sprocket hole:
            // 1. Deep dark solid center hole (darker than elevated #292A2D capsule)
            p.setStyle(Paint.Style.FILL);
            p.setColor(dark?0xFF151517:0xFFD4D4D0);
            c.drawCircle(cx,cy,outerR,p);
            // 2. One continuous thick solid outer ring (NO breaks, NO inner thin circle!)
            float ringW=Math.max(dp(4.0f),outerR*0.185f);
            int ringCol=dark?0xFFD6D6DA:0xFF202024;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(ringW);
            p.setColor(ringCol);
            c.drawCircle(cx,cy,outerR-ringW*0.5f,p);
            // 3. Six bold inward-pointing cassette sprocket teeth every 60 degrees!
            p.setStrokeWidth(Math.max(dp(3.4f),outerR*0.155f));
            p.setStrokeCap(Paint.Cap.BUTT);
            p.setColor(ringCol);
            float rStart=outerR-ringW*0.75f;
            float rEnd=outerR-ringW-Math.max(dp(4.8f),outerR*0.21f);
            for(int i=0;i<6;i++){
                double a=Math.toRadians(angle+i*60f);
                float cos=(float)Math.cos(a), sin=(float)Math.sin(a);
                c.drawLine(cx+cos*rStart,cy+sin*rStart,cx+cos*rEnd,cy+sin*rEnd,p);
            }
        }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(), h=getHeight();
            if(w<=0||h<=0)return;
            float cy=h*0.5f;
            // Elevated matte graphite capsule (LIGHTER than #1A1A1C hero card, ZERO border!)
            float winH=Math.min(h-dp(2),dp(70));
            float winW=Math.max(winH*2.8f,Math.min(w-dp(44),w*0.68f));
            int winFill=dark?0xFF292A2D:0xFFE6E6E2;
            winRect.set((w-winW)*0.5f,cy-winH*0.5f,(w+winW)*0.5f,cy+winH*0.5f);
            p.setStyle(Paint.Style.FILL);
            p.setColor(winFill);
            c.drawRoundRect(winRect,winH*0.5f,winH*0.5f,p);
            // Large reels concentric with the left and right capsule semicircles (~80% of capsule height!)
            float outerR=winH*0.395f;
            float leftCx=winRect.left+winH*0.5f;
            float rightCx=winRect.right-winH*0.5f;
            drawReel(c,leftCx,cy,outerR);
            drawReel(c,rightCx,cy,outerR);
            // Crisp symmetric 9-tick center tape gauge between the two reels (matches Concept 1)
            float innerLeft=leftCx+outerR+dp(10);
            float innerRight=rightCx-outerR-dp(10);
            if(innerRight>innerLeft+dp(16)){
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(1.4f));
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setColor(dark?0xFF66666C:0xFF8C8C92);
                float[] heights={0.72f,0.28f,0.28f,0.28f,0.92f,0.28f,0.28f,0.28f,0.72f};
                float span=Math.min(innerRight-innerLeft,dp(54));
                float x0=w*0.5f-span*0.5f;
                for(int i=0;i<heights.length;i++){
                    float tx=x0+(span*i)/(heights.length-1);
                    float hh=winH*0.21f*heights[i];
                    c.drawLine(tx,cy-hh,tx,cy+hh,p);
                }
            }
        }
    }
    View recordButton(boolean stop){
        if(material){
            // Canonical Google Material 3 Expressive Record Pill / Shape-Morphed Stop Button
            return new View(this){
                final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
                final RectF r=new RectF();
                final Path micPath=PathParser.createPathFromPathData(path("mic"));
                protected void onDraw(Canvas c){
                    float w=getWidth(), h=getHeight();
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(danger);
                    float rad=stop?dp(18):h*0.5f;
                    r.set(0,0,w,h);
                    c.drawRoundRect(r,rad,rad,p);
                    if(stop){
                        float s=dp(10);
                        p.setColor(Color.WHITE);
                        r.set(w*0.5f-s,h*0.5f-s,w*0.5f+s,h*0.5f+s);
                        c.drawRoundRect(r,dp(4),dp(4),p);
                    }else{
                        c.save();
                        float sz=dp(24);
                        c.translate((w-sz)*0.5f,(h-sz)*0.5f);
                        c.scale(sz/24f,sz/24f);
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(2.1f);
                        p.setStrokeCap(Paint.Cap.ROUND);
                        p.setStrokeJoin(Paint.Join.ROUND);
                        p.setColor(Color.WHITE);
                        c.drawPath(micPath,p);
                        c.restore();
                    }
                }
            };
        }
        // Authentic Nothing OS 3.0 / Nothing X Record Stadium Pill & Tactile Ring Stop (Concept 1)
        return new View(this){
            final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            final RectF r=new RectF();
            final Path micPath=PathParser.createPathFromPathData(path("mic"));
            protected void onDraw(Canvas c){
                float w=getWidth(), h=getHeight();
                if(stop){
                    float rad=Math.min(w,h)*0.5f-dp(2.4f);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(bg);
                    c.drawCircle(w*0.5f,h*0.5f,rad,p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(dp(2.5f));
                    p.setColor(fg);
                    c.drawCircle(w*0.5f,h*0.5f,rad,p);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(accent);
                    float s=dp(9.5f);
                    r.set(w*0.5f-s,h*0.5f-s,w*0.5f+s,h*0.5f+s);
                    c.drawRoundRect(r,dp(4),dp(4),p);
                }else{
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(accent);
                    r.set(0,0,w,h);
                    c.drawRoundRect(r,h*0.5f,h*0.5f,p);
                    // Sleek crisp white microphone matching Concept 1 red stadium pill
                    c.save();
                    float sz=dp(24);
                    c.translate((w-sz)*0.5f,(h-sz)*0.5f);
                    c.scale(sz/24f,sz/24f);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(Color.WHITE);
                    r.set(9.0f,2.6f,15.0f,13.4f);
                    c.drawRoundRect(r,3.0f,3.0f,p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(1.85f);
                    p.setStrokeCap(Paint.Cap.ROUND);
                    r.set(5.8f,6.8f,18.2f,16.8f);
                    c.drawArc(r,0f,180f,false,p);
                    c.drawLine(12f,16.8f,12f,20.8f,p);
                    c.drawLine(8.8f,20.8f,15.2f,20.8f,p);
                    c.restore();
                }
            }
        };
    }
    static final int WAVE_HOME=0, WAVE_LIVE=1, WAVE_PLAYER=2;
    class Signal extends View{
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        final int[] levels=new int[LiveWaveform.COLUMNS];
        final boolean player;
        final int mode;
        float progress;
        long waveRevision=-1;
        private int pointer=MotionEvent.INVALID_POINTER_ID;
        private float startX,startY,lastTapX;
        private boolean horizontal,draggingStarted;
        private long lastTapUpMs,lastDoubleTapMs;
        private int tapChainSide;
        private Runnable pendingSingleTap;
        private final int slop=ViewConfiguration.get(Look.this).getScaledTouchSlop();
        java.util.function.DoubleConsumer seek,previewSeek;
        java.util.function.IntConsumer doubleTapStep;
        Runnable cancelSeek;
        private float fraction(float x){
            // Invert the drawn 5..325 track, including its margins.
            return Math.max(0,Math.min(1,(330f*x/Math.max(1,getWidth())-5f)/320f));
        }
        private void endTouch(){
            pointer=MotionEvent.INVALID_POINTER_ID;
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
        }
        void cancelDrag(){
            if(pendingSingleTap!=null){removeCallbacks(pendingSingleTap);pendingSingleTap=null;}
            tapChainSide=0;
            if(pointer==MotionEvent.INVALID_POINTER_ID)return;
            boolean wasDrag=draggingStarted;
            draggingStarted=false;
            endTouch();
            if(wasDrag&&cancelSeek!=null)cancelSeek.run();
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(seek==null)return super.onTouchEvent(e);
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                pointer=e.getPointerId(0);startX=e.getX();startY=e.getY();horizontal=false;draggingStarted=false;
                getParent().requestDisallowInterceptTouchEvent(true);
                if(doubleTapStep==null){
                    draggingStarted=true;
                    previewSeek.accept(fraction(startX));
                }
                return true;
            }
            if(pointer==MotionEvent.INVALID_POINTER_ID)return true;
            int idx=e.findPointerIndex(pointer);
            if(action==MotionEvent.ACTION_CANCEL||idx<0){
                cancelDrag();
            }else if(action==MotionEvent.ACTION_MOVE){
                float x=e.getX(idx);
                if(!horizontal){
                    float dx=Math.abs(x-startX),dy=Math.abs(e.getY(idx)-startY);
                    if(dy>slop&&dy>dx){cancelDrag();return true;}
                    if(dx>slop){
                        horizontal=true;
                        if(pendingSingleTap!=null){removeCallbacks(pendingSingleTap);pendingSingleTap=null;}
                        tapChainSide=0;
                        draggingStarted=true;
                        previewSeek.accept(fraction(x));
                    }
                }else{
                    previewSeek.accept(fraction(x));
                }
            }else if(action==MotionEvent.ACTION_UP||
                    (action==MotionEvent.ACTION_POINTER_UP&&e.getActionIndex()==idx)){
                float x=e.getX(idx);
                float target=fraction(x);
                boolean wasHoriz=horizontal;
                boolean wasDrag=draggingStarted;
                draggingStarted=false;
                endTouch();
                if(wasHoriz||doubleTapStep==null){
                    if(!wasHoriz)super.performClick();
                    if(wasDrag||wasHoriz||doubleTapStep==null)seek.accept(target);
                }else{
                    long now=SystemClock.uptimeMillis();
                    int side=x<getWidth()*0.5f?-1:1;
                    if(tapChainSide==side&&now-lastDoubleTapMs<680){
                        if(pendingSingleTap!=null){removeCallbacks(pendingSingleTap);pendingSingleTap=null;}
                        lastDoubleTapMs=now;
                        doubleTapStep.accept(side*5);
                    }else if(pendingSingleTap!=null&&now-lastTapUpMs<270&&Math.abs(x-lastTapX)<dp(84)){
                        removeCallbacks(pendingSingleTap);pendingSingleTap=null;
                        tapChainSide=side;
                        lastDoubleTapMs=now;
                        doubleTapStep.accept(side*5);
                    }else{
                        tapChainSide=0;
                        lastTapUpMs=now;lastTapX=x;
                        pendingSingleTap=()->{
                            pendingSingleTap=null;
                            super.performClick();
                            seek.accept(target);
                        };
                        postDelayed(pendingSingleTap,230);
                    }
                }
            }
            return true;
        }
        @Override public boolean performClick(){
            super.performClick();
            if(seek==null)return false;
            seek.accept(Math.min(1,progress+.05));return true;
        }
        Signal(boolean player){this(player?WAVE_PLAYER:WAVE_HOME);}
        Signal(int mode){
            super(Look.this);this.mode=mode;this.player=(mode==WAVE_PLAYER);
            double[][] peaks={{.04,.23,.034},{.12,.4,.03},{.182,.16,.02},{.237,.45,.036},{.292,1.08,.042},{.35,.55,.021},{.389,.35,.024},{.467,.83,.03},{.535,.52,.028},{.626,.65,.028},{.675,1.1,.04},{.735,.55,.033},{.796,.19,.015},{.858,.52,.032},{.92,.28,.022}};
            for(int i=0;i<75;i++){
                double t=i/74.,v=0;for(double[] pk:peaks)v+=pk[1]*Math.exp(-Math.pow((t-pk[0])/pk[2],2));
                levels[i]=(int)Math.round(v*(player?7:10)*(.42+.53*Math.abs(Math.sin(t*354.2+Math.cos(t*191)))+.18*Math.cos(t*133.2)));
            }
        }
        void showLive(){
            long rev=RecordingService.waveform.snapshot(levels,waveRevision);
            if(rev!=waveRevision){waveRevision=rev;invalidate();}
        }
        float columnX(int i){return 5+320f*i/(levels.length-1);}
        protected void onDraw(Canvas c){
            float vw=getWidth(), vh=getHeight();
            if(vw<=0||vh<=0)return;
            if(material){
                // Google Material 3 Expressive: 27 thick, chunky, juicy vertical capsule bars!
                // WAVE_LIVE samples exact 1:1 integer indices centered on LiveWaveform.NOW (zero jitter/flicker).
                int count=27;
                float padX=dp(18);
                float span=Math.max(1f,vw-padX*2f);
                float step=span/(count-1);
                float barW=Math.min(dp(5.4f),Math.max(dp(4.4f),step*0.54f));
                float cy=vh*0.5f;
                float maxHalf=vh*(player?0.42f:0.40f);
                int maxLvl=player?7:10;
                float cursorX=player?(padX+span*progress):(padX+span*0.5f);
                int dimBar=dark?0xFF474E5E:0xFFBFC6D6;
                RectF r=new RectF();
                pen.setStyle(Paint.Style.FILL);
                int liveStart=LiveWaveform.NOW-(count/2);
                for(int b=0;b<count;b++){
                    int v=0;
                    if(mode==WAVE_LIVE){
                        int srcIdx=liveStart+b;
                        if(srcIdx>=0&&srcIdx<levels.length)v=levels[srcIdx];
                    }else{
                        int idx0=Math.min(levels.length-1,(int)Math.floor(b*(levels.length/(float)count)));
                        int idx1=Math.min(levels.length-1,(int)Math.ceil((b+1)*(levels.length/(float)count))-1);
                        for(int k=idx0;k<=idx1;k++)v=Math.max(v,levels[k]);
                    }
                    v=Math.min(maxLvl,v);
                    float x=padX+b*step;
                    float norm=v/(float)maxLvl;
                    float shaped=player?(float)Math.pow(norm,1.35):norm;
                    float halfH=Math.max(dp(3.5f),(0.12f+0.88f*shaped)*maxHalf);
                    boolean active=player?(x<=cursorX+step*0.2f):(x<=cursorX+0.5f&&v>0);
                    pen.setColor(active?primary:dimBar);
                    r.set(x-barW*0.5f,cy-halfH,x+barW*0.5f,cy+halfH);
                    c.drawRoundRect(r,barW*0.5f,barW*0.5f,pen);
                }
                // Bold Material 3 Expressive rounded vertical playhead pill
                float curW=dp(player?5.0f:5.8f);
                float curHalf=vh*(player?0.45f:0.42f);
                pen.setColor(player?primary:danger);
                r.set(cursorX-curW*0.5f,cy-curHalf,cursorX+curW*0.5f,cy+curHalf);
                c.drawRoundRect(r,curW*0.5f,curW*0.5f,pen);
                return;
            }
            // Authentic Nothing OS 3.0 dot-matrix circular LED columns (Concept 1 & Concept 2).
            // WAVE_LIVE uses exact 1:1 integer slice centered on LiveWaveform.NOW so every column marches smoothly left with ZERO flicker!
            float padX=dp(mode==WAVE_PLAYER?18:(mode==WAVE_LIVE?16:24));
            float span=Math.max(1f,vw-padX*2f);
            int cols=mode==WAVE_PLAYER?59:49;
            float step=span/(cols-1);
            float cy=vh*0.5f;
            int maxLvl=mode==WAVE_LIVE?8:(mode==WAVE_PLAYER?7:5);
            float dotSpacing=Math.max(dp(2.6f),(vh-dp(mode==WAVE_PLAYER?12:24))/(maxLvl*2f+1f));
            float dotR=Math.min(step*(mode==WAVE_LIVE?0.34f:0.29f),dotSpacing*(mode==WAVE_LIVE?0.38f:0.33f));
            float cursorX=mode==WAVE_PLAYER?(padX+span*progress):(padX+span*0.5f);
            int dimDot=dark?0xFF3E3E44:0xFFC4C4C8;
            int tickCol=dark?0xFF525258:0xFFA0A0A6;
            int liveStart=LiveWaveform.NOW-(cols/2);
            int midCol=cols/2;
            pen.setStyle(Paint.Style.FILL);
            // Crisp readable top & bottom ruler ticks on Home cassette card (clean open wave on Live Recording like Concept 1 right)
            if(mode==WAVE_HOME){
                pen.setColor(tickCol);
                int tickCount=15;
                for(int ti=0;ti<tickCount;ti++){
                    float tx=padX+(span*ti)/(tickCount-1);
                    float th=(ti%2==0)?dp(7.5f):dp(4.2f);
                    c.drawRect(tx-dp(0.6f),dp(1),tx+dp(0.6f),dp(1)+th,pen);
                    c.drawRect(tx-dp(0.6f),vh-dp(1)-th,tx+dp(0.6f),vh-dp(1),pen);
                }
            }
            for(int i=0;i<cols;i++){
                int raw;
                if(mode==WAVE_LIVE){
                    int srcIdx=liveStart+i;
                    raw=(srcIdx>=0&&srcIdx<levels.length)?levels[srcIdx]:0;
                }else{
                    int srcIdx=Math.min(levels.length-1,Math.round(i*(levels.length-1f)/(cols-1f)));
                    raw=levels[srcIdx];
                }
                int v;
                if(mode==WAVE_HOME){
                    // Sculpted Concept 1 idle envelope: valleys taper cleanly down to a single center dot!
                    double t=i/(double)(cols-1);
                    double env=0.88*Math.exp(-Math.pow((t-0.19)/0.075,2))
                            +0.56*Math.exp(-Math.pow((t-0.31)/0.055,2))
                            +1.00*Math.exp(-Math.pow((t-0.42)/0.068,2))
                            +0.64*Math.exp(-Math.pow((t-0.55)/0.055,2))
                            +0.44*Math.exp(-Math.pow((t-0.72)/0.050,2))
                            +0.78*Math.exp(-Math.pow((t-0.86)/0.065,2));
                    double mod=0.55+0.45*Math.abs(Math.sin(i*1.37+0.4));
                    double hVal=env*mod*maxLvl;
                    v=hVal<0.78?0:Math.min(maxLvl,(int)Math.round(hVal));
                }else{
                    v=Math.min(maxLvl,Math.round(raw*(maxLvl/(player?7f:10f))));
                }
                float x=padX+i*step;
                for(int j=-v;j<=v;j++){
                    int dotCol;
                    if(mode==WAVE_HOME){
                        float fade=v==0?0f:(Math.abs(j)/(float)Math.max(1,v));
                        dotCol=dark?blendColor(0xFFEBEBEF,0xFF8C8C92,fade*0.7f):fg;
                    }else if(mode==WAVE_LIVE){
                        if(i>midCol)dotCol=dimDot;
                        else if(v==0)dotCol=dark?0xFFD4D4DA:fg;
                        else{
                            float fade=Math.abs(j)/(float)Math.max(1,v);
                            dotCol=dark?blendColor(0xFFF4F4F6,0xFF9C9CA2,fade*0.58f):fg;
                        }
                    }else{
                        dotCol=x>cursorX?dimDot:fg;
                    }
                    pen.setColor(dotCol);
                    c.drawCircle(x,cy+j*dotSpacing,dotR,pen);
                }
            }
            pen.setColor(accent);
            float lineW=dp(mode==WAVE_PLAYER?1.6f:1.8f);
            float topInset=dp(mode==WAVE_LIVE?14:(mode==WAVE_PLAYER?8:1));
            float botInset=dp(mode==WAVE_LIVE?14:1);
            c.drawRect(cursorX-lineW*0.5f,topInset,cursorX+lineW*0.5f,vh-botInset,pen);
            if(mode==WAVE_PLAYER){
                c.drawCircle(cursorX,topInset,dp(3.0f),pen);
            }
        }
    }
    void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_SHORT).show();}
    void closeOpenSwipeRow(boolean animate){
        SwipeRow cur=openSwipeRow;
        if(cur!=null)cur.close(animate);
    }
    void showActionBar(String message,String actionLabel,int durationMs,Runnable onAction,Runnable onExpire){
        commitPendingActionBar();
        ensureStage();
        if(overlayHost==null)return;
        LinearLayout bar=col();
        final float pillR=26f;
        int barFill, msgInk, btnFill, btnInk, timerCol;
        if(material){
            // Material 3 Expressive elevated Monet-tinted pill snackbar (no harsh border!)
            barFill=dark?blendColor(dim,primary,0.22f):blendColor(color("252934"),primary,0.14f);
            msgInk=0xFFF5F7FC;
            btnFill=dark?primary:tonalBg;
            btnInk=dark?onPrimary:tonalFg;
            timerCol=dark?((primary&0x00FFFFFF)|0xB3000000):((tonalBg&0x00FFFFFF)|0xCC000000);
            bar.setBackground(shape(barFill,pillR));
            bar.setElevation(dp(8));
        }else{
            // Authentic Nothing OS 3.0 OLED bordered pill + bold monochrome/red accent
            barFill=dark?0xFF161618:0xFF141416;
            msgInk=0xFFFFFFFF;
            btnFill=accent;
            btnInk=0xFFFFFFFF;
            timerCol=accent;
            GradientDrawable pillBg=shape(barFill,pillR);
            pillBg.setStroke(Math.max(1,dp(0.85f)),dark?0xFF2B2B31:0xFF28282E);
            bar.setBackground(pillBg);
            bar.setElevation(dp(10));
        }
        bar.setOutlineProvider(new ViewOutlineProvider(){
            @Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(pillR));}
        });
        bar.setClipToOutline(true);
        LinearLayout content=row();
        pad(content,18,12,12,9);
        TextView msgView=put(content,text(message,14,msgInk),0,wrap,1);
        if(material)msgView.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        msgView.setMaxLines(2);msgView.setEllipsize(TextUtils.TruncateAt.END);
        if(actionLabel!=null&&!actionLabel.isEmpty()&&onAction!=null){
            gap(content,10);
            String btnTxt=material?actionLabel:actionLabel.toUpperCase(Locale.ROOT);
            TextView btn=material?text(btnTxt,13.5f,btnInk):mono(btnTxt,11.5f,btnInk);
            if(material)btn.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            else{btn.setTypeface(Typeface.create(Typeface.MONOSPACE,Typeface.BOLD));btn.setLetterSpacing(0.06f);}
            pad(btn,14,7,14,7);
            btn.setBackground(shape(btnFill,18));
            put(content,btn,wrap,wrap,0);
            hit(btn,actionLabel,()->{
                Haptics.click(this);
                dismissActionBar(false);
                onAction.run();
            });
        }
        bar.addView(content,new LinearLayout.LayoutParams(fill,wrap));
        // Subtle inset rounded countdown track + active progress bar
        FrameLayout timerWrap=new FrameLayout(this);
        pad(timerWrap,20,0,20,7);
        View timerTrack=new View(this);
        timerTrack.setBackground(shape(material?0x2EFFFFFF:0xFF2A2A30,2));
        timerWrap.addView(timerTrack,new FrameLayout.LayoutParams(fill,dp(2.5f)));
        View timerLine=new View(this);
        timerLine.setBackground(shape(timerCol,2));
        timerWrap.addView(timerLine,new FrameLayout.LayoutParams(fill,dp(2.5f)));
        bar.addView(timerWrap,new LinearLayout.LayoutParams(fill,wrap));
        int widthDp=getResources().getConfiguration().screenWidthDp;
        int maxW=widthDp>=560?dp(480):fill;
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(maxW,wrap,BOTTOM|CENTER_HORIZONTAL);
        lp.setMargins(dp(18),0,dp(18),dp(16)+insetBottom);
        actionBarView=bar;
        actionBarExpire=onExpire;
        actionBarTimer=()->dismissActionBar(true);
        if(dockSlot!=null){
            dockSlot.animate().cancel();
            dockSlot.animate().alpha(0f).setDuration(130).setInterpolator(EASE)
                    .withEndAction(()->{if(actionBarView!=null&&dockSlot!=null)dockSlot.setVisibility(View.INVISIBLE);}).start();
        }
        overlayHost.addView(bar,lp);
        bar.setTranslationY(dp(26));bar.setAlpha(0f);bar.setScaleX(0.96f);bar.setScaleY(0.96f);
        bar.animate().translationY(0f).alpha(1f).scaleX(1f).scaleY(1f).setDuration(210).setInterpolator(EASE).start();
        bar.post(()->{
            if(actionBarView!=bar)return;
            timerLine.setPivotX(0f);
            timerLine.setScaleX(1f);
            timerLine.animate().scaleX(0f).setDuration(durationMs).setInterpolator(new android.view.animation.LinearInterpolator()).start();
        });
        lookUi.postDelayed(actionBarTimer,durationMs);
    }
    void dismissActionBar(boolean commit){
        if(actionBarTimer!=null){lookUi.removeCallbacks(actionBarTimer);actionBarTimer=null;}
        Runnable expire=actionBarExpire;
        actionBarExpire=null;
        View bar=actionBarView;
        actionBarView=null;
        if(bar!=null&&overlayHost!=null){
            bar.animate().cancel();
            bar.animate().translationY(dp(20)).alpha(0f).setDuration(150).setInterpolator(EASE)
                    .withEndAction(()->{if(overlayHost!=null)overlayHost.removeView(bar);}).start();
        }
        if(dockSlot!=null){
            dockSlot.animate().cancel();
            dockSlot.setVisibility(View.VISIBLE);
            dockSlot.animate().alpha(1f).setDuration(170).setInterpolator(EASE).start();
        }
        if(commit&&expire!=null)expire.run();
    }
    void commitPendingActionBar(){
        if(actionBarTimer!=null){lookUi.removeCallbacks(actionBarTimer);actionBarTimer=null;}
        Runnable expire=actionBarExpire;
        actionBarExpire=null;
        View bar=actionBarView;
        actionBarView=null;
        if(bar!=null&&overlayHost!=null){
            bar.animate().cancel();
            overlayHost.removeView(bar);
        }
        if(dockSlot!=null){
            dockSlot.animate().cancel();
            dockSlot.setVisibility(View.VISIBLE);
            dockSlot.setAlpha(1f);
        }
        if(expire!=null)expire.run();
    }
    final class SwipeRow extends FrameLayout {
        private final View fgView,topicBtn,deleteBtn;
        private final float actionW;
        private final int slop;
        private final Path clipPath=new Path();
        private final RectF clipRect=new RectF();
        private final float[] clipRadii;
        private float downX,downY,startTx;
        private boolean decided,dragging,crossedDetent,tapToClose;
        private VelocityTracker vt;
        private android.animation.ValueAnimator snapAnim;
        SwipeRow(View foreground,Runnable onTopic,Runnable onDelete){
            this(foreground,false,0,1,onTopic,onDelete);
        }
        SwipeRow(View foreground,boolean pillCard,Runnable onTopic,Runnable onDelete){
            this(foreground,pillCard,0,1,onTopic,onDelete);
        }
        SwipeRow(View foreground,boolean pillCard,int segIdx,int segTotal,Runnable onTopic,Runnable onDelete){
            super(Look.this);
            this.fgView=foreground;
            this.actionW=dp(84);
            this.slop=ViewConfiguration.get(Look.this).getScaledTouchSlop();
            setClipChildren(true);
            int btnW=Math.round(actionW)-dp(6);
            float topR,botR;
            if(pillCard&&material){
                topR=segTotal<=1?22f:(segIdx==0?22f:6f);
                botR=segTotal<=1?22f:(segIdx==segTotal-1?22f:6f);
            }else if(pillCard){
                topR=28f;botR=28f;
            }else{
                topR=16f;botR=16f;
            }
            float tPx=dp(topR), bPx=dp(botR);
            this.clipRadii=pillCard?new float[]{tPx,tPx,tPx,tPx,bPx,bPx,bPx,bPx}:null;
            LinearLayout left=col();left.setGravity(CENTER);
            left.setBackground(pillCard&&material?segmentedBg(segIdx,segTotal,tonalBg):shape(material?tonalBg:(dark?0xFF242428:0xFFE1E0DC),topR));
            put(left,icon("layers",18,material?tonalFg:fg),20,20,0);gap(left,2);
            TextView tLbl=text(tr("Тема","Topic"),11,material?tonalFg:fg);tLbl.setGravity(CENTER);
            left.addView(tLbl,new LinearLayout.LayoutParams(wrap,wrap));
            hit(left,tr("Перенести в тему","Move to topic"),()->{
                Haptics.tick(Look.this);
                close(true);
                if(onTopic!=null)onTopic.run();
            });
            left.setVisibility(View.INVISIBLE);left.setAlpha(0f);
            FrameLayout.LayoutParams llp=new FrameLayout.LayoutParams(btnW,fill,Gravity.START|CENTER_VERTICAL);
            int vMar=pillCard?(material?0:2):5;
            llp.setMargins(0,dp(vMar),0,dp(vMar));
            addView(left,llp);
            this.topicBtn=left;

            LinearLayout right=col();right.setGravity(CENTER);
            right.setBackground(pillCard&&material?segmentedBg(segIdx,segTotal,danger):shape(danger,topR));
            put(right,icon("trash",18,Color.WHITE),20,20,0);gap(right,2);
            TextView dLbl=text(tr("Удалить","Delete"),11,Color.WHITE);dLbl.setGravity(CENTER);
            right.addView(dLbl,new LinearLayout.LayoutParams(wrap,wrap));
            hit(right,tr("Удалить запись","Delete recording"),()->{
                Haptics.heavy(Look.this);
                close(false);
                if(onDelete!=null)onDelete.run();
            });
            right.setVisibility(View.INVISIBLE);right.setAlpha(0f);
            FrameLayout.LayoutParams rlp=new FrameLayout.LayoutParams(btnW,fill,END|CENTER_VERTICAL);
            rlp.setMargins(0,dp(vMar),0,dp(vMar));
            addView(right,rlp);
            this.deleteBtn=right;

            if(pillCard){
                if(material){
                    foreground.setBackground(segmentedBg(segIdx,segTotal,card));
                }else{
                    GradientDrawable fgBg=shape(card,28);
                    if(!dark)fgBg.setStroke(Math.max(1,dp(0.5f)),rule);
                    foreground.setBackground(fgBg);
                }
            }else{
                foreground.setBackgroundColor(bg);
            }
            addView(foreground,new FrameLayout.LayoutParams(fill,fill));
        }
        @Override protected void dispatchDraw(Canvas c){
            if(clipRadii!=null&&getWidth()>0&&getHeight()>0){
                clipPath.reset();
                clipRect.set(0,0,getWidth(),getHeight());
                clipPath.addRoundRect(clipRect,clipRadii,Path.Direction.CW);
                int save=c.save();
                c.clipPath(clipPath);
                super.dispatchDraw(c);
                c.restoreToCount(save);
                return;
            }
            super.dispatchDraw(c);
        }
        private void updateOffset(float tx){
            fgView.setTranslationX(tx);
            if(tx>1f){
                float p=Math.min(1f,tx/actionW);
                topicBtn.setVisibility(View.VISIBLE);
                topicBtn.setAlpha(p);
                topicBtn.setScaleX(0.86f+0.14f*p);
                topicBtn.setScaleY(0.86f+0.14f*p);
                deleteBtn.setVisibility(View.INVISIBLE);
            }else if(tx<-1f){
                float p=Math.min(1f,-tx/actionW);
                deleteBtn.setVisibility(View.VISIBLE);
                deleteBtn.setAlpha(p);
                deleteBtn.setScaleX(0.86f+0.14f*p);
                deleteBtn.setScaleY(0.86f+0.14f*p);
                topicBtn.setVisibility(View.INVISIBLE);
            }else{
                topicBtn.setVisibility(View.INVISIBLE);topicBtn.setAlpha(0f);
                deleteBtn.setVisibility(View.INVISIBLE);deleteBtn.setAlpha(0f);
            }
        }
        void close(boolean animate){
            if(openSwipeRow==this)openSwipeRow=null;
            if(snapAnim!=null){snapAnim.cancel();snapAnim=null;}
            fgView.animate().cancel();
            if(!animate){updateOffset(0f);return;}
            animateTo(0f);
        }
        private void animateTo(float target){
            if(snapAnim!=null){snapAnim.cancel();snapAnim=null;}
            if(Math.abs(target)>1f){
                if(openSwipeRow!=null&&openSwipeRow!=this)openSwipeRow.close(true);
                openSwipeRow=this;
            }else if(openSwipeRow==this){
                openSwipeRow=null;
        dockSlot=null;
            }
            float from=fgView.getTranslationX();
            if(Math.abs(from-target)<0.5f){updateOffset(target);return;}
            snapAnim=android.animation.ValueAnimator.ofFloat(from,target);
            snapAnim.setDuration(190);
            snapAnim.setInterpolator(EASE);
            snapAnim.addUpdateListener(a->updateOffset((float)a.getAnimatedValue()));
            snapAnim.start();
        }
        @Override public boolean onInterceptTouchEvent(MotionEvent e){
            int act=e.getActionMasked();
            if(act==MotionEvent.ACTION_DOWN){
                if(snapAnim!=null){snapAnim.cancel();snapAnim=null;}
                downX=e.getX();downY=e.getY();
                startTx=fgView.getTranslationX();
                decided=false;dragging=false;crossedDetent=false;tapToClose=false;
                if(openSwipeRow!=null&&openSwipeRow!=this)openSwipeRow.close(true);
                boolean open=Math.abs(startTx)>dp(4);
                if(open){
                    boolean onRightBtn=startTx<0&&downX>=getWidth()-actionW;
                    boolean onLeftBtn=startTx>0&&downX<=actionW;
                    if(!onRightBtn&&!onLeftBtn){
                        tapToClose=true;
                        return true;
                    }
                }
                return false;
            }
            if(act==MotionEvent.ACTION_MOVE){
                float dx=e.getX()-downX, dy=e.getY()-downY;
                if(!decided){
                    if(Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)*1.15f){
                        decided=true;dragging=true;
                        if(openSwipeRow!=null&&openSwipeRow!=this)openSwipeRow.close(true);
                        if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
                        if(vt!=null)vt.recycle();
                        vt=VelocityTracker.obtain();
                        vt.addMovement(e);
                        return true;
                    }else if(Math.abs(dy)>slop){
                        decided=true;dragging=false;
                    }
                }
            }
            return false;
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            int act=e.getActionMasked();
            if(vt==null)vt=VelocityTracker.obtain();
            vt.addMovement(e);
            if(act==MotionEvent.ACTION_DOWN){
                return true;
            }
            if(act==MotionEvent.ACTION_MOVE){
                float dx=e.getX()-downX, dy=e.getY()-downY;
                if(!dragging&&Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)*1.1f){
                    dragging=true;tapToClose=false;
                    if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
                }
                if(dragging){
                    float raw=startTx+dx;
                    float clamped;
                    if(raw>actionW)clamped=actionW+(raw-actionW)*0.2f;
                    else if(raw<-actionW)clamped=-actionW+(raw+actionW)*0.2f;
                    else clamped=raw;
                    updateOffset(clamped);
                    boolean over=Math.abs(clamped)>actionW*0.48f;
                    if(over&&!crossedDetent){crossedDetent=true;Haptics.tick(Look.this);}
                    else if(!over&&Math.abs(clamped)<actionW*0.25f)crossedDetent=false;
                }
                return true;
            }
            if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){
                if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
                float vx=0f;
                if(vt!=null){vt.computeCurrentVelocity(1000);vx=vt.getXVelocity();vt.recycle();vt=null;}
                if(tapToClose&&!dragging){
                    close(true);
                    return true;
                }
                float cur=fgView.getTranslationX();
                if(cur<-actionW*0.45f||(cur<-dp(16)&&vx<-650f))animateTo(-actionW);
                else if(cur>actionW*0.45f||(cur>dp(16)&&vx>650f))animateTo(actionW);
                else close(true);
                dragging=false;tapToClose=false;
                return true;
            }
            return super.onTouchEvent(e);
        }
    }
    LinearLayout head(String s,Runnable back){
        LinearLayout l=put(root,row(),fill,60,0);
        if(back!=null){
            if(material){
                View bBtn=put(l,icon("back",20,tonalFg),40,40,0);
                bBtn.setBackground(shape(tonalBg,20));
                hit(bBtn,tr("Назад","Back"),back);
                gap(l,12);
            }else{
                action(l,"back",tr("Назад","Back"),back);
            }
        }
        if(s==null){
            int lw=material?164:116, lh=material?42:24;
            View v=put(l,logo(),lw,lh,0);v.setContentDescription("Umarell");spring(l);
        }else if(!material&&s.equals(s.toUpperCase(Locale.ROOT))){
            TextView tv=put(l,mono(s,12,dark?0xFFDCDCDC:fg),0,wrap,1);
            tv.setLetterSpacing(0.10f);
        }else{
            TextView tv=put(l,text(s,material?21:19,fg),0,wrap,1);
            tv.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        }
        return l;
    }
    void heading(LinearLayout box,String s){
        if(!material){
            TextView v=put(box,mono(s.toUpperCase(Locale.ROOT),11,muted),fill,28,0);
            v.setLetterSpacing(0.11f);
            return;
        }
        TextView v=put(box,text(s,14,muted),fill,34,0);v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
    }
    TextView pill(LinearLayout box,String s,Runnable act){
        TextView t=put(box,text(s,15,material?onPrimary:bg),fill,48,0);t.setGravity(CENTER);
        t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        t.setBackground(shape(material?primary:fg,28));return hit(t,null,act);
    }
    LinearLayout item(LinearLayout box,String icon,String title,String desc,Runnable act){
        LinearLayout r=add(box,row());r.setMinimumHeight(dp(50));pad(r,3,9,3,9);
        if(icon!=null){put(r,icon(icon,material?20:19,fg),24,26,0);gap(r,12);}
        LinearLayout labels=put(r,col(),0,wrap,1);
        TextView t=add(labels,text(title,15,fg));
        if(material)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        if(desc!=null&&!desc.isEmpty()){gap(labels,3);add(labels,text(desc,12,muted));}
        if(act!=null)hit(r,null,act);
        return r;
    }
    Dialog dialog;
    LinearLayout bottom(String title){
        return bottom(title,null);
    }
    LinearLayout bottom(String title,java.util.function.Consumer<LinearLayout> addTopic){
        closeSheet();
        Dialog d=new Dialog(this,dark?android.R.style.Theme_Material_Dialog_NoActionBar:android.R.style.Theme_Material_Light_Dialog_NoActionBar);
        dialog=d;
        ScrollView sv=new ScrollView(this);
        LinearLayout b=col();sv.addView(b);b.setPadding(dp(22),dp(material?10:12),dp(22),dp(24)+insetBottom);
        GradientDrawable sb=shapeRadii(sheet,28,0);
        if(!material)sb.setStroke(Math.max(1,dp(0.75f)),rule);
        sv.setBackground(sb);
        if(material){
            LinearLayout hRow=add(b,row());hRow.setGravity(CENTER);pad(hRow,0,2,0,8);
            View drag=new View(this);
            drag.setBackground(shape((muted&0x00FFFFFF)|0x66000000,2));
            put(hRow,drag,34,4,0);
        }
        LinearLayout header=put(b,row(),fill,52,0);
        TextView name=put(header,text(title,19,fg),addTopic==null?0:wrap,wrap,addTopic==null?1:0);single(name);
        if(material)name.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        if(addTopic!=null){
            name.setMaxWidth(dp(Math.max(100,getResources().getConfiguration().screenWidthDp-150)));
            action(header,"plus",tr("Новая тема","New topic"),()->addTopic.accept(b));
            spring(header);
        }
        action(header,"close",tr("Закрыть","Close"),d::dismiss);
        gap(b,6);
        d.setContentView(sv);
        Window w=d.getWindow();w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.setGravity(BOTTOM|CENTER_HORIZONTAL);
        w.setNavigationBarColor(sheet);
        w.setDimAmount(.62f);w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        d.setCanceledOnTouchOutside(true);d.show();
        int widthDp=getResources().getConfiguration().screenWidthDp;
        w.setLayout(widthDp>=560?dp(520):fill,wrap);
        sv.setTranslationY(dp(44));sv.setAlpha(0f);
        sv.animate().translationY(0f).alpha(1f).setDuration(210).setInterpolator(EASE).start();
        return b;
    }
    void closeSheet(){if(dialog!=null)dialog.dismiss();dialog=null;}
    void option(LinearLayout b,String symbol,String s,String detail,Runnable act){
        LinearLayout v=item(b,symbol,s,detail,()->{closeSheet();act.run();});
        put(v,icon("next",16,muted),22,22,0);
    }
    void confirm(String message,Runnable task){
        LinearLayout b=bottom(tr("Подтверждение","Confirm"));
        add(b,text(message,16,fg));gap(b,18);
        pill(b,tr("Удалить","Delete"),()->{closeSheet();task.run();});
    }
    EditText field(LinearLayout box,String hint,String initial,boolean multi){
        EditText t=new EditText(this);t.setTextColor(fg);t.setHintTextColor(muted);t.setHint(hint);
        t.setSingleLine(!multi);if(multi){t.setMinLines(3);t.setMaxLines(6);}
        t.setBackground(shape(bg,16));pad(t,14,12,14,12);
        t.setTextSize(16);t.setText(initial);t.setSelection(initial.length());add(box,t);return t;
    }
}
