package cn.qaiu.pocketdrive;

import android.app.AlertDialog;
import android.graphics.Color;
import android.net.Uri;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.util.*;
import is.xyz.mpv.MPVLib;
import org.json.JSONObject;

final class NativePlayer implements SurfaceHolder.Callback {
    private final Viewer viewer;
    private final MainActivity host;
    private final Uri uri;
    private final MPVLib mpv=MPVLib.INSTANCE;
    private final Set<String> tried=new HashSet<>();
    private final Runnable tick=this::update;
    private SurfaceView surface;
    private TextView info,pause;
    private SeekBar seek;
    private boolean alive,attached,started,dragging,paused,stereo=true;
    private long lastAudio;
    private int seconds;
    private AlertDialog menu;

    NativePlayer(Viewer v,Uri uri){
        this.viewer=v;this.uri=uri;host=(MainActivity)v.host;
    }
    void start()throws Exception{
        String pem=Aria.certificates(host);
        MPVLib.lastEvent=0;
        mpv.create(host.getApplicationContext());
        option("config","no");option("idle","yes");option("terminal","no");
        option("load-scripts","no");option("sub-auto","no");option("audio-file-auto","no");
        option("access-references","no");option("load-unsafe-playlists","no");
        option("tls-verify","yes");option("tls-ca-file",pem);
        option("vo","gpu");option("gpu-context","android");option("opengl-es","yes");
        option("hwdec","mediacodec-copy");option("ao","audiotrack,opensles,");
        option("audio-spdif","");option("audio-channels","stereo");
        option("alang","zh,chi,zho,cmn,en,eng");option("slang","zh,chi,zho");
        option("cache","yes");option("demuxer-max-bytes","48MiB");
        option("start",String.valueOf(Math.max(0,viewer.row.optInt("resume"))));
        mpv.init();alive=true;
        viewer.stage.removeAllViews();
        LinearLayout root=new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        surface=new SurfaceView(host);
        surface.setKeepScreenOn(true);
        root.addView(surface,new LinearLayout.LayoutParams(-1,0,1));
        info=viewer.text("libmpv · 正在缓冲…",13);
        root.addView(info,-1,viewer.dp(42));
        seek=new SeekBar(host);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){dragging=true;}
            public void onProgressChanged(SeekBar s,int p,boolean user){}
            public void onStopTrackingTouch(SeekBar s){
                dragging=false;
                if(alive)command("seek",String.valueOf(s.getProgress()),"absolute+keyframes");
            }
        });
        root.addView(seek,-1,viewer.dp(36));
        LinearLayout bar=new LinearLayout(host);bar.setGravity(Gravity.CENTER);
        viewer.button(bar,"暂停",()->command("cycle","pause"));
        pause=(TextView)bar.getChildAt(0);
        viewer.button(bar,"音轨",()->tracks(true));
        viewer.button(bar,"字幕",()->tracks(false));
        viewer.button(bar,"更多",this::options);
        root.addView(bar,-1,-2);
        surface.getHolder().addCallback(this);
        viewer.stage.addView(root,-1,-1);
    }
    void option(String key,String value){mpv.setOptionString(key,value);}
    void command(String... args){if(alive)mpv.command(args);}
    String get(String key){String v=mpv.getPropertyString(key);return v==null?"":v;}
    void set(String key,String value){if(alive)mpv.setPropertyString(key,value);}
    int number(String key){Double v=mpv.getPropertyDouble(key);return v==null?0:v.intValue();}
    public void surfaceCreated(SurfaceHolder holder){
        if(!alive)return;
        mpv.attachSurface(holder.getSurface());attached=true;
        option("force-window","yes");
        if(!started){
            command("loadfile","file".equals(uri.getScheme())?uri.getPath():uri.toString(),"replace");
            started=true;
        }else{
            set("vo","gpu");
            if(!paused)set("pause","no");
        }
        lastAudio=SystemClock.elapsedRealtime();host.ui.post(tick);
    }
    public void surfaceChanged(SurfaceHolder holder,int f,int w,int h){
        set("android-surface-size",w+"x"+h);
    }
    public void surfaceDestroyed(SurfaceHolder holder){
        if(!attached)return;
        host.ui.removeCallbacks(tick);
        paused=get("pause").equals("yes");
        set("pause","yes");set("vo","null");set("force-window","no");
        mpv.detachSurface();attached=false;
    }
    void options(){
        String[] choices={"0.75×","1×","1.25×","1.5×","2×",stereo?"自动声道":"混音至双声道","软件解码","系统播放器"};
        menu=new AlertDialog.Builder(host).setTitle("播放设置").setItems(choices,(d,i)->{
            if(!alive)return;
            if(i<5)set("speed",choices[i].replace("×",""));
            if(i==5){stereo=!stereo;set("audio-channels",stereo?"stereo":"auto-safe");}
            if(i==6)set("hwdec","no");
            if(i==7)fallback();
        }).show();
    }
    int count(){return Math.min(256,number("track-list/count"));}
    void tracks(boolean audio){
        ArrayList<String> labels=new ArrayList<>(), ids=new ArrayList<>();
        String key=audio?"aid":"sid";
        if(!audio){labels.add("关闭字幕");ids.add("no");}
        for(int i=0,n=count();i<n;i++){
            String k="track-list/"+i+"/";
            if(!get(k+"type").equals(audio?"audio":"sub"))continue;
            ids.add(get(k+"id"));
            labels.add(("#"+get(k+"id")+"  "+get(k+"lang")+" "+get(k+"title")+" · "+get(k+"codec")+" "+get(k+"demux-channels")).trim());
        }
        if(ids.isEmpty()){host.hint("没有可用音轨");return;}
        menu=new AlertDialog.Builder(host).setTitle(audio?"选择音轨":"内嵌字幕")
            .setSingleChoiceItems(labels.toArray(new String[0]),ids.indexOf(get(key)),(d,i)->{
                set(key,ids.get(i));tried.clear();lastAudio=SystemClock.elapsedRealtime();d.dismiss();
            }).show();
    }
    String clock(int t){return String.format(Locale.ROOT,"%d:%02d:%02d",t/3600,t/60%60,t%60);}
    void update(){
        if(!alive||!attached)return;
        if(MPVLib.lastEvent==7){
            if(seconds==0){fallback();return;}
            info.setText("播放结束");seconds=0;pause.setText("重播");
            pause.setOnClickListener(v->{started=false;MPVLib.lastEvent=0;option("start","0");
                command("loadfile","file".equals(uri.getScheme())?uri.getPath():uri.toString());
                set("pause","no");pause.setOnClickListener(x->command("cycle","pause"));host.ui.postDelayed(tick,500);});
            return;
        }
        if(MPVLib.lastEvent==8){
            seconds=number("time-pos");int duration=number("duration");
            if(!dragging){seek.setMax(duration);seek.setProgress(seconds);}
            boolean stopped=get("pause").equals("yes");
            pause.setText(stopped?"继续":"暂停");surface.setKeepScreenOn(!stopped);
            String msg=clock(seconds)+" / "+clock(duration)+"  ·  "+get("audio-codec-name")+" "+get("audio-out-params/channels");
            long now=SystemClock.elapsedRealtime();
            if(stopped||get("paused-for-cache").equals("yes")||!get("audio-out-params/format").isEmpty())lastAudio=now;
            if(now-lastAudio>4000){
                tried.add(get("aid"));
                for(int i=0,n=count();i<n;i++){
                    String k="track-list/"+i+"/";
                    if(!get(k+"type").equals("audio"))continue;
                    msg="音频未输出，请检查设备或更换音轨";
                    if(tried.add(get(k+"id"))){
                        set("aid",get(k+"id"));lastAudio=now;msg="正在尝试其他音轨";break;
                    }
                }
            }
            info.setText(msg);
        }
        host.ui.postDelayed(tick,600);
    }
    void fallback(){
        stop();viewer.nativePlayer=null;
        viewer.systemPlay(uri);
    }
    void stop(){
        if(!alive)return;
        if(menu!=null)menu.dismiss();
        if(attached)surfaceDestroyed(surface.getHolder());
        if(surface!=null)surface.getHolder().removeCallback(this);
        alive=false;mpv.destroy();
        String id=JSONObject.quote(viewer.row.optString("file_id"));
        host.js("playPosition("+id+","+seconds+")");
        try{viewer.row.put("resume",seconds);}catch(Exception ignored){}
    }
}
