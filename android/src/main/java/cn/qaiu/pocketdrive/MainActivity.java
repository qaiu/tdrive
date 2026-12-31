package cn.qaiu.pocketdrive;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public class MainActivity extends Activity {
    final Drive drive=new Drive();
    final Handler ui=new Handler(Looper.getMainLooper());
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    boolean profileAsked;
    final Stack<JSONObject> dirs=new Stack<>();
    Vault vault;
    LinearLayout layout;
    TextView status;
    String code,user,device,downloadId,mode;
    JSONObject source;
    long deadline,interval,next;
    boolean active,busy;
    int epoch;

    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    void hint(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    TextView label(String s,int size){
        TextView v=new TextView(this);
        v.setText(s);v.setTextSize(size);v.setTextColor(dark?0xffe4ebff:0xff182e54);
        v.setPadding(dp(8),dp(8),dp(8),dp(8));
        layout.addView(v,-1,-2);
        return v;
    }
    Button button(LinearLayout parent,String s,Runnable action){
        Button b=new Button(this,null,android.R.attr.borderlessButtonStyle);
        b.setText(s);b.setTextColor(dark?0xff9ab5ff:0xff2449c9);b.setTextSize(15);
        b.setOnClickListener(v->{if(!busy)action.run();});
        if(parent==layout)parent.addView(b,-1,dp(54));
        else parent.addView(b,new LinearLayout.LayoutParams(0,dp(54),1));
        return b;
    }
    void header(String title){
        layout.removeAllViews();
        label("T盘    /    非官方客户端",13).setTextColor(dark?0xff9ab5ff:0xff3155ee);
        label(title,25).setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        status=label("",14);
    }
    int skin;
    boolean dark;
    void palette(){
        dark=skin==2 || skin==0 && (getResources().getConfiguration().uiMode&48)==32;
        setTheme(dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        int bg=dark?0xff10141e:0xfff4f6fa;
        getWindow().getDecorView().setSystemUiVisibility(dark?0:8208);
        getWindow().setStatusBarColor(bg);getWindow().setNavigationBarColor(bg);
        if(layout!=null)layout.setBackgroundColor(bg);
        if(shell!=null){
            shell.setBackgroundColor(bg);
            js("applySkin("+skin+","+dark+")");
        }
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration config){
        super.onConfigurationChanged(config);
        palette();
        if(shell==null){if(code==null)login();else waiting();}
    }
    void invite(){
        Uri page=Uri.parse("https://www.workbuddy.cn/events/invitee/?inviteCode=k2fzgc1mx&fromSource=invite_general");
        try{startActivity(new Intent(Intent.ACTION_VIEW,page).addCategory(Intent.CATEGORY_BROWSABLE));}
        catch(ActivityNotFoundException e){hint("未找到可用的浏览器");}
    }
    WindowInsets windowInsets;
    void applyInsets(){
        WindowInsets i=windowInsets;
        if(i==null&&layout!=null)i=layout.getRootWindowInsets();
        if(i==null||layout==null)return;
        int left=i.getSystemWindowInsetLeft(),top=i.getSystemWindowInsetTop();
        int right=i.getSystemWindowInsetRight(),bottom=i.getSystemWindowInsetBottom();
        View decor=getWindow().getDecorView();
        if(layout.getWidth()>0&&layout.getHeight()>0&&decor.getWidth()>0&&decor.getHeight()>0){
            // Only pad by the part of the system bars (or keyboard) that actually
            // overlaps this view. Older or OEM windows may already be inset by the decor.
            int[] pos=new int[2],origin=new int[2];
            layout.getLocationInWindow(pos);decor.getLocationInWindow(origin);
            int x=pos[0]-origin[0],y=pos[1]-origin[1];
            left=Math.max(0,Math.min(left,left-x));
            top=Math.max(0,Math.min(top,top-y));
            right=Math.max(0,Math.min(right,x+layout.getWidth()-(decor.getWidth()-right)));
            bottom=Math.max(0,Math.min(bottom,y+layout.getHeight()-(decor.getHeight()-bottom)));
        }
        if(shell==null){left+=dp(14);right+=dp(14);top+=dp(16);bottom+=dp(8);}
        if(layout.getPaddingLeft()!=left||layout.getPaddingTop()!=top||layout.getPaddingRight()!=right||layout.getPaddingBottom()!=bottom)
            layout.setPadding(left,top,right,bottom);
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        skin=getPreferences(0).getInt("skin",0);
        layout=new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        palette();
        layout.setOnApplyWindowInsetsListener((v,i)->{
            windowInsets=i;
            applyInsets();
            // The root consumes the insets once; the WebView must not add them again.
            if(Build.VERSION.SDK_INT>=30)return WindowInsets.CONSUMED;
            return i.consumeSystemWindowInsets().consumeStableInsets();
        });
        layout.getViewTreeObserver().addOnGlobalLayoutListener(this::applyInsets);
        setContentView(layout);
        vault=new Vault(this);transfers=new Transfers(this);
        device=getPreferences(0).getString("device",UUID.randomUUID().toString());
        getPreferences(0).edit().putString("device",device).apply();
        try{
            String value=vault.read();
            if(value!=null && value.startsWith("pending ")){
                JSONObject pending=new JSONObject(value.substring(8));
                long remaining=pending.getLong("until")-System.currentTimeMillis();
                if(remaining>0 && remaining<=86400000){
                    user=pending.getString("user");
                    code=pending.getString("code");
                    interval=pending.getLong("delay");
                    deadline=SystemClock.elapsedRealtime()+remaining;
                    next=SystemClock.elapsedRealtime()+interval;
                    waiting();
                    return;
                }
                vault.clear();
            }else if(value!=null&&value.startsWith("account ")){
                JSONObject savedUser=new JSONObject(value.substring(8));
                drive.ticket=savedUser.getString("ticket");
                drive.nick=savedUser.optString("nick");drive.account=savedUser.optString("account");drive.avatar=savedUser.optString("avatar");
            }else drive.ticket=value;
        }catch(Exception e){vault.clear();hint("请重新授权");}
        if(drive.ticket!=null)files(); else login();
    }
    interface Work {Runnable run()throws Exception;}
    void task(String message,Work work){
        if(busy)return;
        busy=true;
        int generation=epoch;
        message(message);
        worker.execute(()->{
            try {
                Runnable done=work.run();
                ui.post(()->{
                    if(generation!=epoch || isDestroyed())return;
                    busy=false;message("");done.run();
                });
            }catch(Exception e){
                ui.post(()->{
                    if(generation!=epoch || isDestroyed())return;
                    busy=false;
                    String msg=e instanceof Drive.Failure?e.getMessage():
                        e instanceof JSONException?"接口响应格式异常":"请检查网络或文件权限";
                    message(msg+" · 可重试");
                    if(code!=null){next=SystemClock.elapsedRealtime()+Math.max(interval,10000);schedule();}
                });
            }
        });
    }
    void login(){
        layout.setGravity(Gravity.CENTER_VERTICAL);header("连接腾讯网盘");
        message("非官方客户端  ·  设备授权");
        label("在浏览器中登录腾讯网盘，核对授权码和 T盘 名称。确认授权后，切回T盘即可。",17);
        label("授权后本机可读写和删除网盘文件。请只确认自己发起的请求。",14);
        Button start=button(layout,"打开浏览器授权",()->task("正在申请设备码…",()->{
            JSONObject r=drive.auth(null,device);
            String dc=r.getString("device_code"),uc=r.getString("user_code");
            long seconds=r.getLong("expires_in"),delay=r.getLong("interval");
            if(seconds<=0||delay<=0||seconds>86400||dc.isEmpty()||uc.isEmpty())throw new Drive.Failure("设备码无效");
            return ()->{
                code=dc;user=uc;interval=delay*1000;
                deadline=SystemClock.elapsedRealtime()+seconds*1000;
                next=SystemClock.elapsedRealtime()+interval;
                try {
                    vault.save("pending "+Drive.args("user",user,"code",code,"delay",interval,
                        "until",System.currentTimeMillis()+seconds*1000));
                }catch(Exception ignored){hint("请保持T盘在后台运行");}
                waiting();browser();schedule();
            };
        }));
        start.setTextColor(-1);
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xff3155ee);bg.setCornerRadius(dp(18));start.setBackground(bg);
        button(layout,"注册 WorkBuddy · 申请网盘内测",this::invite);
    }
    void browser(){
        Uri uri=Uri.parse(Drive.HOST+"/scenario/mcp-tickets/auth").buildUpon()
            .appendQueryParameter("user_code",user).appendQueryParameter("agent_name","T盘").build();
        try{startActivity(new Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE));}
        catch(ActivityNotFoundException e){hint("未找到浏览器");}
    }
    void waiting(){
        header("授权码   "+user);
        message("等待浏览器确认，请在完成后切回T盘");
        button(layout,"重新打开授权页",this::browser);
        Button cancel=button(layout,"取消授权请求",this::cancel);
        cancel.setOnClickListener(v->cancel());
    }
    void cancel(){
        vault.clear();epoch++;busy=false;code=null;user=null;ui.removeCallbacks(poller);login();
    }
    final Runnable poller=this::poll;
    void schedule(){
        ui.removeCallbacks(poller);
        if(active && code!=null && !busy)
            ui.postDelayed(poller,Math.max(0,Math.min(next,deadline)-SystemClock.elapsedRealtime()));
    }
    void poll(){
        if(!active||code==null||busy)return;
        if(SystemClock.elapsedRealtime()>=deadline){cancel();hint("授权码已过期");return;}
        final String dc=code;
        task("正在确认授权…",()->{
            JSONObject r=drive.auth(dc,device);
            String error=r.optString("error");
            if(!error.isEmpty())return ()->{
                if(error.equals("slow_down"))interval+=5000;
                else if(!error.equals("authorization_pending")){
                    cancel();hint(error.equals("access_denied")?"已拒绝授权":"授权失效，请重试");return;
                }
                message("等待确认…");next=SystemClock.elapsedRealtime()+interval;schedule();
            };
            String ticket=r.getString("ticket_id");
            if(!ticket.matches("[!-~]{1,8192}"))throw new Drive.Failure("授权响应无效");
            return ()->{
                if(SystemClock.elapsedRealtime()>=deadline){cancel();hint("授权码已过期");return;}
                vault.clear();code=null;user=null;drive.ticket=ticket;
                drive.profile(r);try{saveAccount();}catch(Exception e){hint("本次登录仅在内存中有效");}
                files();
            };
        });
    }
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] r){super.onRequestPermissionsResult(req,p,r);if(req==71){if(r.length>0&&r[0]==0)Pairing.scan(this);else hint("请允许使用相机扫码");}}
    @Override protected void onResume(){super.onResume();active=true;schedule();}
    @Override protected void onPause(){if(viewer!=null&&viewer.player!=null)viewer.player.pause();active=false;ui.removeCallbacks(poller);super.onPause();}
    @Override protected void onDestroy(){transfers.close();thumbs.close();if(viewer!=null)viewer.dismiss();epoch++;worker.shutdownNow();ui.removeCallbacksAndMessages(null);super.onDestroy();}

    String dir(){return dirs.empty()?"":id(dirs.peek());}
    static String id(JSONObject row){return row.optString("file_id");}
    static String name(JSONObject row){return row.optString("name");}
    static boolean folder(JSONObject row){return row.optInt("file_type",0)==0;}
    android.webkit.WebView shell;
    List<JSONObject> data=new ArrayList<>();
    JSONArray jobs=new JSONArray();
    Transfers transfers;
    long downloadSize;
    String downloadName;
    final Thumb thumbs=new Thumb(this);
    void saveAccount() throws Exception{
        vault.save("account "+Drive.args("ticket",drive.ticket,"nick",drive.nick,"account",drive.account,"avatar",drive.avatar));
    }
    boolean ready;
    void js(String code){if(ready && shell!=null)shell.evaluateJavascript(code,null);}
    void render(){
        transfers.config();
        js("libraryPath("+JSONObject.quote(Library.hash("local:"+drive.ticket))+","+new JSONArray(dirs)+")");
        js("identity("+JSONObject.quote(drive.nick)+","+JSONObject.quote(drive.account)+","+JSONObject.quote(Build.MODEL)+","+JSONObject.quote(drive.avatar)+")");
        js("update("+new JSONArray(data)+","+JSONObject.quote(dirs.empty()?"":name(dirs.peek()))+","+JSONObject.quote(mode==null?"":mode)+")");
        js("transfer("+jobs+")");
    }
    void message(String s){
        if(shell==null)status.setText(s);
        else js("feedback("+JSONObject.quote(s)+","+busy+")");
    }
    void files(){
        if(shell==null){
            layout.removeAllViews();
            shell=new android.webkit.WebView(this);palette();
            shell.getSettings().setJavaScriptEnabled(true);shell.getSettings().setDomStorageEnabled(true);
            shell.getSettings().setAllowFileAccess(false);
            shell.getSettings().setAllowContentAccess(false);
            shell.getSettings().setBlockNetworkLoads(true);
            shell.addJavascriptInterface(new Bridge(),"Android");
            shell.setWebViewClient(new android.webkit.WebViewClient(){
                public boolean shouldOverrideUrlLoading(android.webkit.WebView w,android.webkit.WebResourceRequest r){return true;}
                public void onPageFinished(android.webkit.WebView w,String url){
                    if(w!=shell)return;
                    ready=true;palette();render();files();
                }
            });
            layout.addView(shell,new LinearLayout.LayoutParams(-1,0,1));
            layout.requestApplyInsets();
            try(InputStream in=getAssets().open("index.html")){
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                byte[] buf=new byte[8192];int n;
                while((n=in.read(buf))>0)bytes.write(buf,0,n);
                shell.loadDataWithBaseURL("https://pocket.invalid/",bytes.toString("UTF-8").replace("<html lang=",dark?"<html class='dark android-native' lang=":"<html class='android-native' lang="),"text/html","UTF-8",null);
            }catch(Exception e){hint("界面加载失败");}
            return;
        }
        String parent=dir();
        thumbs.reset();data=new ArrayList<>();render();
        task("读取目录…",()->{
            List<JSONObject> rows=drive.list(parent);
            if(!profileAsked&&drive.ticket!=null){profileAsked=true;drive.loadProfile();}
            return ()->{data=rows;if(!drive.nick.isEmpty()||!drive.account.isEmpty())try{saveAccount();}catch(Exception ignored){}render();};
        });
    }
    public class Bridge {
        @android.webkit.JavascriptInterface public void library(int number,String json){
            ui.post(()->{if(shell!=null&&drive.ticket!=null)Library.request(MainActivity.this,number,json);});
        }
        @android.webkit.JavascriptInterface public void browse(String json){
            ui.post(()->{
                if(shell==null||drive.ticket==null)return;
                try{
                    JSONObject q=new JSONObject(json);
                    JSONObject r=q.optJSONObject("row");
                    String op=q.getString("op");
                    if(op.equals("open")){openViewer(r);return;}
                    if(op.equals("external")){ExternalOpen.start(MainActivity.this,r);return;}
                    if(busy)return;
                    switch(op){
                    case "jump":
                        JSONArray route=q.getJSONArray("path");
                        dirs.clear();for(int n=0;n<route.length();n++)dirs.push(route.getJSONObject(n));
                        js("go(1)"); files();break;
                    case "open":openViewer(r);break;
                    case "delete":confirm("确认从云端删除「"+name(r)+"」？",()->task("正在删除…",()->{
                        drive.api("file/delete","file_id",id(r));return ()->{js("libraryDeleted("+JSONObject.quote(id(r))+")");files();};
                    }));break;
                    case "download":saveCopy(r);break;
                    case "thumb":thumbs.extra(r);break;
                    }
                }catch(Exception e){hint("条目无效");}
            });
        }
        @android.webkit.JavascriptInterface public void act(String a,int i){
            ui.post(()->{
                if(shell==null||isDestroyed())return;
                if(a.equals("thumb")){thumbs.request(i);return;}
                if(a.equals("invite")){invite();return;}
                if(a.equals("skin")&&i>=0&&i<=2){skin=i;getPreferences(0).edit().putInt("skin",i).apply();palette();return;}
                if(busy){hint("请等待当前任务完成");return;}
                switch(a){
                    case "exit":if(transfers.count>0||transfers.scanning)moveTaskToBack(true);else finish();break;
                    case "sync":transfers.sync();break;
                    case "selectSync":transfers.pick("sync");break;
                    case "selectDown":transfers.pick("down");break;
                    case "resetDirs":if(transfers.count==0&&!transfers.scanning)transfers.reset();else hint("请等待传输完成");break;
                    case "retry":transfers.retry(i);break;
                    case "pause":case "resume":case "cancelDownload":transfers.control(i,a.equals("cancelDownload")?"cancel":a);break;
                    case "threads":if(i>=1&&i<=16) getPreferences(0).edit().putInt("threads",i).apply();break;
                    case "useBuiltin":getPreferences(0).edit().putBoolean("useBuiltin",i!=0).apply();break;
                    case "refresh":files();break;
                    case "up":if(!dirs.empty())dirs.pop();else mode=null;files();break;
                    case "root":dirs.clear();mode=null;js("go(1)");files();break;
                    case "paste":if(mode!=null)paste();break;
                    case "cancel":mode=null;render();break;
                    case "open":case "actions":
                        if(i<0||i>=data.size())return;
                        JSONObject row=data.get(i);
                        if(a.equals("open")&&folder(row)){dirs.push(row);js("go(1)");files();}
                        else if(mode==null && a.equals("open"))openViewer(row);
                        else if(mode==null)actions(row);
                        break;
                    case "folderUpload":pick(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),5);break;
                    case "backup":transfers.auto();break;
                    case "scan":Pairing.scan(MainActivity.this);break;
                    case "mkdir":input(null);break;
                    case "upload":pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true),1);break;
                    case "logout":if(transfers.count>0||transfers.scanning){hint("请等待传输完成");return;}confirm("退出本机登录并重置目录授权？云端文件会保留。",()->{
                        epoch++;ExternalOpen.delete(new File(getCacheDir(),"external"));transfers.clearParts();transfers.list.clear();transfers.reset();thumbs.reset();thumbs.cache.evictAll();drive.nick="";drive.account="";drive.avatar="";profileAsked=false;vault.clear();drive.ticket=null;dirs.clear();mode=null;data.clear();jobs=new JSONArray();
                        layout.removeAllViews();shell.destroy();shell=null;ready=false;login();layout.requestApplyInsets();
                    });break;
                }
            });
        }
    }
    void confirm(String msg,Runnable run){
        new AlertDialog.Builder(this).setMessage(msg).setNegativeButton("取消",null)
            .setPositiveButton("确定",(d,i)->run.run()).show();
    }
    Viewer viewer;
    void openViewer(JSONObject row){
        if(row==null||drive.ticket==null)return;
        if(viewer!=null&&viewer.isShowing())viewer.dismiss();
        viewer=new Viewer(this,drive,row,()->actions(row));
        viewer.setOnDismissListener(d->{if(viewer==d)viewer=null;});
        viewer.show();
    }
    void saveCopy(JSONObject row){
        downloadName=name(row);downloadId=id(row);downloadSize=row.optLong("size",-1);
        if(!transfers.path("down").isEmpty()){transfers.download(downloadId,downloadName,null,downloadSize);return;}
        pick(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,name(row)),2);
    }
    void actions(JSONObject row){
        String[] options=folder(row)?new String[]{"重命名","复制","移动","删除"}:
            new String[]{"重命名","复制","移动","删除","下载到…","用其他应用打开"};
        new AlertDialog.Builder(this).setTitle(name(row)).setItems(options,(d,i)->{
            switch(i){
                case 0:input(row);break;
                case 1:case 2:source=row;mode=options[i];files();break;
                case 3:confirm("确认从云端删除「"+name(row)+"」"+(folder(row)?"及其全部内容":"")+"？",()->
                    task("正在删除…",()->{drive.api("file/delete","file_id",id(row));return ()->{js("libraryDeleted("+JSONObject.quote(id(row))+")");files();};}));break;
                case 4:saveCopy(row);break;
                case 5:ExternalOpen.start(this,row);break;
            }
        }).show();
    }
    void paste(){
        String dest=dir(),src=id(source);
        for(JSONObject ancestor:dirs)if(id(ancestor).equals(src)){hint("无法选择自身或子目录");return;}
        boolean copy="复制".equals(mode);
        task(mode+"中…",()->{
            if(copy)drive.api("file/copy","src_file_ids",new JSONArray().put(src),"dest_dir_id",dest,"conflict_strategy","rename");
            else drive.api("file/move","file_id",src,"dest_dir_id",dest);
            return ()->{mode=null;files();};
        });
    }
    void input(JSONObject row){
        EditText text=new EditText(this);
        text.setSingleLine();
        String old=row==null?"":name(row);
        int dot=row!=null&&!folder(row)?old.lastIndexOf('.'):-1;
        if(row!=null&&!Drive.suffix(row).isEmpty())dot=old.length()-Drive.suffix(row).length();
        final String keep=dot>0?old.substring(dot):"";
        text.setText(dot>0?old.substring(0,dot):old);
        new AlertDialog.Builder(this).setTitle(row==null?"新建文件夹":dot>0?"重命名（保留 "+old.substring(dot)+"）":"重命名")
            .setView(text).setNegativeButton("取消",null).setPositiveButton("确定",(d,i)->{
                String n=text.getText().toString().trim();
                if(n.isEmpty()||n.contains("/")||n.contains("\\")||n.equals(".")||n.equals("..")){hint("名称无效");return;}
                task("保存中…",()->{
                    if(row==null)drive.api("dir/create","parent_id",dir(),"name",n);
                    else drive.api("file/rename","file_id",id(row),"new_name",!keep.isEmpty()&&n.length()>keep.length()&&n.regionMatches(true,n.length()-keep.length(),keep,0,keep.length())?n.substring(0,n.length()-keep.length()):n);
                    return this::files;
                });
            }).show();
    }
    void pick(Intent intent,int request){
        try{startActivityForResult(intent.addCategory(Intent.CATEGORY_OPENABLE),request);}
        catch(ActivityNotFoundException e){hint("缺少系统文件选择器");}
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(result!=RESULT_OK||data==null||drive.ticket==null)return;
        Uri uri=data.getData();
        if(req==1){
            Set<Uri> selected=new LinkedHashSet<>();
            ClipData clip=data.getClipData();
            if(clip!=null)for(int i=0;i<clip.getItemCount();i++)selected.add(clip.getItemAt(i).getUri());
            if(uri!=null)selected.add(uri);
            for(Uri source:selected)transfers.upload(source,dir(),"本地文件");
            if(!selected.isEmpty())js("kind=0;go(2)");
        }else if(uri!=null&&"content".equals(uri.getScheme())){
            if(req==5)transfers.folder(uri);
            if(req==2&&downloadId!=null)transfers.download(downloadId,downloadName,uri,downloadSize);
            if(req==3||req==4)transfers.set(req==3?"sync":"down",uri,data.getFlags());
        }
    }
    @Override public void onBackPressed(){
        if(code!=null){cancel();return;}
        if(busy){moveTaskToBack(true);return;}
        if(shell!=null){js("back()");return;}
        if(!dirs.empty()){dirs.pop();files();}
        else if(mode!=null){mode=null;files();}
        else finish();
    }
}
