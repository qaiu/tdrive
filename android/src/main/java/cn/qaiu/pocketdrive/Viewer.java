package cn.qaiu.pocketdrive;

import android.app.*;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.HttpURLConnection;
import java.util.*;
import java.util.concurrent.*;
import java.nio.charset.*;
import org.json.JSONObject;

final class Viewer extends Dialog {
    final Activity host;
    final Drive drive;
    final JSONObject row;
    final Runnable menu;
    final ExecutorService pool=Executors.newSingleThreadExecutor();
    volatile HttpURLConnection link;
    volatile boolean stopped;
    LinearLayout root;
    FrameLayout stage;
    TextView note;
    VideoView player;
    NativePlayer nativePlayer;
    PdfRenderer pdf;
    int page,serial;
    File tmp;
    Viewer(Activity h,Drive d,JSONObject r,Runnable m){
        super(h,((MainActivity)h).dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        host=h;drive=d;row=r;menu=m;
        setOwnerActivity(h);
    }
    boolean dark(){return ((MainActivity)host).dark;}
    int dp(int n){return (int)(n*host.getResources().getDisplayMetrics().density);}
    TextView text(String s,int size){
        TextView t=new TextView(host);t.setText(s);t.setTextSize(size);
        t.setTextColor(dark()?0xffe7edff:0xff253354);t.setGravity(Gravity.CENTER);return t;
    }
    void button(LinearLayout bar,String name,Runnable r){
        TextView t=text(name,16);t.setTextColor(dark()?0xff98b4ff:0xff3155ee);t.setOnClickListener(v->r.run());
        bar.addView(t,dp(76),dp(54));
    }
    protected void onCreate(Bundle saved){
        super.onCreate(saved);
        root=new LinearLayout(host);root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);root.setBackgroundColor(dark()?0xff10141e:0xfff4f7ff);
        getWindow().getDecorView().setSystemUiVisibility(dark()?0:8208);
        LinearLayout bar=new LinearLayout(host);bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(dark()?0xff1a2131:Color.WHITE);root.addView(bar,-1,-2);
        button(bar,"‹ 返回",this::dismiss);
        TextView title=text(row.optString("name"),16);
        title.setSingleLine();title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView external=text("用其他应用打开",14);
        external.setTextColor(dark()?0xff98b4ff:0xff3155ee);
        external.setOnClickListener(v->openExternal());
        bar.addView(external,dp(112),dp(54));
        button(bar,"更多",()->{dismiss();menu.run();});
        stage=new FrameLayout(host);root.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        loading("正在打开文件");
        pool.execute(this::load);
    }
    void loading(String s){
        stage.removeAllViews();
        LinearLayout box=new LinearLayout(host);box.setOrientation(LinearLayout.VERTICAL);box.setGravity(Gravity.CENTER);
        ProgressBar p=new ProgressBar(host);
        p.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(0xff4568ff));
        box.addView(p,dp(38),dp(38));note=text(s,14);box.addView(note,-1,dp(64));
        stage.addView(box,-1,-1);
    }
    void post(Runnable r){host.runOnUiThread(()->{if(!stopped&&isShowing())r.run();});}
    void fail(String s){
        post(()->{
            stage.removeAllViews();
            LinearLayout box=new LinearLayout(host);box.setOrientation(LinearLayout.VERTICAL);box.setGravity(Gravity.CENTER);
            box.addView(text(s,16),-1,dp(100));
            button(box,"用其他应用打开",this::openExternal);
            ((TextView)box.getChildAt(box.getChildCount()-1)).setLayoutParams(new LinearLayout.LayoutParams(-1,dp(54)));
            button(box,"下载",()->{dismiss();((MainActivity)host).saveCopy(row);});stage.addView(box,-1,-1);
        });
    }
    void openExternal(){
        dismiss();
        ExternalOpen.start((MainActivity)host,row);
    }
    void load(){
        try{
            File local=row.optBoolean("offline")?Library.disk((MainActivity)host,row.getString("file_id")):null;
            if(local==null)link=drive.content(row.getString("file_id"));
            if(stopped)return;
            if(local==null&&link.getResponseCode()!=200){fail("读取失败 HTTP "+link.getResponseCode());return;}
            String n=row.optString("name").toLowerCase(Locale.ROOT);
            String ext=n.substring(n.lastIndexOf('.')+1);
            String mime=local!=null?"":String.valueOf(link.getContentType()).toLowerCase(Locale.ROOT);
            try(BufferedInputStream in=new BufferedInputStream(local!=null?new FileInputStream(local):link.getInputStream())){
                in.mark(256);
                byte[] prefix=new byte[32];int len=0;
                while(len<32){int r=in.read(prefix,len,32-len);if(r<0)break;len+=r;}
                in.reset();
                String magic=new String(prefix,0,len,StandardCharsets.ISO_8859_1);
                if(mime.startsWith("video/")||mime.startsWith("audio/")||magic.startsWith("ID3")||
                    magic.startsWith("OggS")||magic.startsWith("fLaC")||magic.startsWith("RIFF")&&!magic.contains("WEBP")||
                    magic.contains("ftyp")&&!magic.matches("(?s).*ftyp(hei.|avif|mif1).*")||
                    ext.matches("mp4|m4v|mov|mkv|hevc|h265|x265|m2ts|mts|vob|dts|ac3|eac3|truehd|webm|3gp|avi|mp3|aac|flac|wav|ogg|m4a|opus")){
                    Uri uri=local!=null?Uri.fromFile(local):Uri.parse(link.getURL().toString());
                    post(()->play(uri));return;
                }
                boolean document=magic.startsWith("%PDF")||ext.equals("pdf")||mime.contains("application/pdf");
                boolean office=ext.matches("docx|xlsx|pptx|odt|ods|odp")||magic.startsWith("PK")&&(mime.contains("officedocument")||!n.contains("."));
                boolean image=mime.startsWith("image/")||ext.matches("jpg|jpeg|bmp|png|gif|webp|heic|avif")||
                    magic.startsWith("ÿØ")||magic.contains("PNG")||magic.contains("WEBP")||magic.startsWith("GIF");
                boolean plain=mime.startsWith("text/")||ext.matches("txt|log|md|csv|json|xml|html|java|py|js|css|yaml|yml|ini|sql|srt|kt|cpp|c|h|go");
                if(!document&&!image&&!office){
                    if(!plain&&(magic.indexOf(0)>=0||magic.startsWith("PK")||magic.startsWith("ÐÏ"))){
                        post(this::openExternal);return;
                    }
                    byte[] b=new byte[1024*1024];int pos=0;
                    while(pos<b.length){int r=in.read(b,pos,b.length-pos);if(r<0)break;pos+=r;}
                    String charset=magic.startsWith("ÿþ")||magic.startsWith("þÿ")?"UTF-16":"UTF-8";
                    String value=new String(b,0,pos,charset);
                    if(value.contains("�")&&charset.equals("UTF-8"))value=new String(b,0,pos,"GB18030");
                    showText(value+(pos==b.length?"\n… 仅显示前 1 MB":""));return;
                }
                long size=local!=null?local.length():link.getContentLengthLong(),max=128L*1024*1024;
                if(size>max){fail("文件超过 128 MB，请下载后打开");return;}
                tmp=File.createTempFile("viewer-",".tmp",host.getCacheDir());
                try(OutputStream out=new FileOutputStream(tmp)){
                    byte[] block=new byte[65536];int count;long total=0,last=0;
                    while((count=in.read(block))!=-1){
                        if(stopped)return;
                        total+=count;if(total>max){fail("文件过大，请下载后打开");return;}
                        out.write(block,0,count);
                        if(SystemClock.elapsedRealtime()-last>160){
                            last=SystemClock.elapsedRealtime();
                            String progress=size>0?total*100/size+"%":total/1024+" KB";
                            post(()->note.setText("正在加载   "+progress));
                        }
                    }
                }
                if(office){showText(Office.read(tmp));return;}
                if(document){
                    pdf=new PdfRenderer(ParcelFileDescriptor.open(tmp,ParcelFileDescriptor.MODE_READ_ONLY));
                    post(this::pages);return;
                }
                BitmapFactory.Options o=new BitmapFactory.Options();
                o.inJustDecodeBounds=true;BitmapFactory.decodeFile(tmp.getPath(),o);
                o.inJustDecodeBounds=false;o.inSampleSize=1;
                while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>3200)o.inSampleSize*=2;
                Bitmap bitmap=BitmapFactory.decodeFile(tmp.getPath(),o);
                if(bitmap==null)fail("此设备无法解码图片");else post(()->picture(bitmap));
            }
        }catch(Exception e){fail("预览失败，请检查网络或下载原文件");}
        finally{if(link!=null)link.disconnect();}
    }
    void play(Uri u){
        try{nativePlayer=new NativePlayer(this,u);nativePlayer.start();}
        catch(Exception|LinkageError e){if(nativePlayer!=null)nativePlayer.stop();nativePlayer=null;systemPlay(u);}
    }
    void systemPlay(Uri u){
        stage.removeAllViews();stage.setBackgroundColor(Color.BLACK);
        player=new VideoView(host);
        MediaController controller=new MediaController(host);
        stage.addView(player,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        player.setMediaController(controller);controller.setAnchorView(stage);
        ProgressBar spinner=new ProgressBar(host);
        stage.addView(spinner,new FrameLayout.LayoutParams(dp(42),dp(42),Gravity.CENTER));
        player.setOnPreparedListener(mp->{
            spinner.setVisibility(View.GONE);
            if(mp.getVideoWidth()==0){
                TextView t=text("正在播放音频",18);t.setTextColor(Color.WHITE);
                stage.addView(t,-1,-1);
            }
            int start=row.optInt("resume",0);
            if(start>0)player.seekTo(start*1000);
            player.start();controller.show(3000);
        });
        player.setOnErrorListener((mp,w,e)->{fail("播放失败，可能不支持该编码");return true;});
        player.setVideoURI(u);
    }
    void showText(String s){
        post(()->{
            stage.removeAllViews();ScrollView scroll=new ScrollView(host);
            TextView t=text(s.isEmpty()?"没有可显示的文字":s,16);t.setTextIsSelectable(true);
            t.setGravity(Gravity.START);t.setLineSpacing(dp(5),1);t.setPadding(dp(18),dp(18),dp(18),dp(24));
            scroll.addView(t);scroll.setBackgroundColor(dark()?0xff1a2131:Color.WHITE);stage.addView(scroll,-1,-1);
        });
    }
    void pages(){
        LinearLayout bar=new LinearLayout(host);bar.setGravity(Gravity.CENTER);
        TextView count=text("",15);
        int total=pdf.getPageCount();
        button(bar,"上一页",()->{if(page>0){page--;render(count,total);}});
        bar.addView(count,new LinearLayout.LayoutParams(0,-2,1));
        button(bar,"下一页",()->{if(page+1<total){page++;render(count,total);}});
        root.addView(bar,-1,-2);render(count,total);
    }
    void render(TextView label,int total){
        int target=page,token=++serial;
        label.setText((target+1)+" / "+total);
        loading("正在渲染第 "+(target+1)+" 页");
        pool.execute(()->{
            if(token!=serial||stopped)return;
            try(PdfRenderer.Page p=pdf.openPage(target)){
                float ratio=2400f/Math.max(p.getWidth(),p.getHeight());
                Bitmap b=Bitmap.createBitmap(Math.max(1,(int)(p.getWidth()*ratio)),Math.max(1,(int)(p.getHeight()*ratio)),Bitmap.Config.ARGB_8888);
                b.eraseColor(Color.WHITE);p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                post(()->{if(token==serial)picture(b);else b.recycle();});
            }catch(Exception e){fail("无法显示此页");}
        });
    }
    void picture(Bitmap b){
        stage.removeAllViews();
        ImageView view=new ImageView(host);view.setImageBitmap(b);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);stage.addView(view,-1,-1);
        ScaleGestureDetector zoom=new ScaleGestureDetector(host,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            public boolean onScale(ScaleGestureDetector d){
                float z=Math.min(5,Math.max(1,view.getScaleX()*d.getScaleFactor()));
                view.setScaleX(z);view.setScaleY(z);
                if(z==1){view.setTranslationX(0);view.setTranslationY(0);}return true;
            }
        });
        GestureDetector pan=new GestureDetector(host,new GestureDetector.SimpleOnGestureListener(){
            public boolean onDown(MotionEvent e){return true;}
            public boolean onDoubleTap(MotionEvent e){
                float z=view.getScaleX()>1?1:2;
                view.setScaleX(z);view.setScaleY(z);view.setTranslationX(0);view.setTranslationY(0);return true;
            }
            public boolean onScroll(MotionEvent a,MotionEvent e,float x,float y){
                float limit=(view.getScaleX()-1)/2,w=view.getWidth()*limit,h=view.getHeight()*limit;
                view.setTranslationX(Math.max(-w,Math.min(w,view.getTranslationX()-x)));
                view.setTranslationY(Math.max(-h,Math.min(h,view.getTranslationY()-y)));return true;
            }
        });
        stage.setOnTouchListener((v,e)->{zoom.onTouchEvent(e);if(!zoom.isInProgress())pan.onTouchEvent(e);return true;});
    }
    @Override public void dismiss(){
        if(!stopped){
            stopped=true;
            if(nativePlayer!=null)nativePlayer.stop();
            if(player!=null){
                int t=player.getCurrentPosition()/1000;
                ((MainActivity)host).js("playPosition("+JSONObject.quote(row.optString("file_id"))+","+t+")");
                player.stopPlayback();
            }
            pool.execute(()->{if(pdf!=null)pdf.close();if(tmp!=null)tmp.delete();});
            pool.shutdown();
        }
        super.dismiss();
    }
}
