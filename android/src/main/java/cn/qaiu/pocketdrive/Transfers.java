package cn.qaiu.pocketdrive;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

final class Transfers {
    final MainActivity h;
    final ContentResolver resolver;
    final SharedPreferences settings;
    final ExecutorService files=Executors.newCachedThreadPool();
    final List<Job> pending=new ArrayList<>();
    boolean closed;
    final ExecutorService scan=Executors.newSingleThreadExecutor();
    int count;
    boolean scanning;
    final List<Job> list=new ArrayList<>();
    Transfers(MainActivity h){
        this.h=h;resolver=h.getContentResolver();settings=h.getPreferences(0);
    }
    void close(){closed=true;pending.clear();clearParts();files.shutdownNow();scan.shutdownNow();h.ui.removeCallbacks(update);}
    void clearParts(){
        for(Job j:list){
            if(j.aria!=null){j.aria.stop(true);j.aria.clean();}
            if(j.active)j.d.stopControlled(true,false);
            if(!j.active||!j.running)j.d.cleanSpool();
        }
    }
    void control(int i,String action){
        if(i<0||i>=list.size())return;
        Job j=list.get(i);
        if(j.state.equals("已完成")||j.state.equals("已取消")||j.state.equals("保存中")||j.d.saving&&j.active)return;
        if(j.kind==0&&j.d.finishing)return;
        boolean cancel=action.equals("cancel");
        if(!cancel&&!action.equals("pause")&&!action.equals("resume"))return;
        Drive d=j.d;
        if(action.equals("resume")){
            if(!j.state.equals("已暂停"))return;
            if(j.running||pending.contains(j)){
                if(j.resumeAfterStop)return;
                if(j.kind==1||j.restartUpload){
                    // The worker is exiting; restart it when it has stopped.
                    j.resumeAfterStop=true;
                    return;
                }
                j.released=false;
                d.continueControlled();
                if(j.aria!=null&&j.aria.paused){j.aria.paused=false;}
                j.state="传输中";
                refresh();pump();
                return;
            }
            if(!j.active){
                if(j.aria!=null)j.aria.paused=false;
                queue(j);
            }
            return;
        }
        if(!cancel&&!j.active)return;
        if(!cancel&&j.state.startsWith("失败"))return;
        j.resumeAfterStop=false;
        if(!j.active){
            if(cancel){
                j.state="已取消";
                if(j.aria!=null)j.aria.clean();
                d.cleanSpool();
            }
            refresh();return;
        }
        if(pending.remove(j)){
            j.state=cancel?"已取消":"已暂停";
            if(j.aria!=null){j.aria.stop(cancel);if(cancel)j.aria.clean();}
            if(cancel){d.cleanSpool();}
            j.active=false;count--;
            refresh();pump();return;
        }
        Aria a=j.aria;
        if(a!=null){
            a.stop(cancel);
            if(cancel)d.stopControlled(true,false);
        }else{
            boolean hold=j.kind==0&&!cancel;
            d.stopControlled(cancel,hold);
            if(hold){
                d.note="继续时接着上传；若存储服务器断开连接，将从头重新上传";
                j.released=true;
            }
        }
        j.state=cancel?"已取消":"已暂停";
        refresh();pump();
    }
    void pump(){
        if(closed)return;
        int running=0;
        for(Job j:list)if(j.running&&!j.released)running++;
        while(running<3&&!pending.isEmpty()){
            Job j=pending.remove(0);
            j.running=true;j.released=false;running++;
            files.execute(j::run);
        }
    }
    String path(String key){return settings.getString(key,"");}
    void config(){
        h.js("settings("+JSONObject.quote(path("syncLabel"))+","+JSONObject.quote(path("downLabel"))+","+settings.getInt("threads",4)+","+Aria.binary(h).canExecute()+","+settings.getBoolean("useBuiltin",false)+")");
    }
    void pick(String key){
        int req=key.equals("sync")?3:4;
        try{h.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),req);}
        catch(Exception e){h.hint("系统未提供目录选择器");}
    }
    void set(String key,Uri tree,int flags){
        try{
            int grant=Intent.FLAG_GRANT_READ_URI_PERMISSION|(key.equals("down")?Intent.FLAG_GRANT_WRITE_URI_PERMISSION:0);
            resolver.takePersistableUriPermission(tree,flags&grant);
            String label=DocumentsContract.getTreeDocumentId(tree);
            settings.edit().putString(key,tree.toString()).putString(key+"Label",label).apply();
            config();h.hint("已选择 "+label);
        }catch(Exception e){h.hint("授权失败，请重新选择目录");}
    }
    void reset(){
        for(String key:new String[]{"sync","down"}){
            String url=path(key);
            if(!url.isEmpty())for(UriPermission p:resolver.getPersistedUriPermissions())if(p.getUri().toString().equals(url))
                try{resolver.releasePersistableUriPermission(p.getUri(),(p.isReadPermission()?1:0)|(p.isWritePermission()?2:0));}catch(Exception ignored){}
        }
        settings.edit().remove("sync").remove("syncLabel").remove("down").remove("downLabel").apply();config();
    }
    final class Job{
        final Drive d=new Drive();
        final int kind;
        volatile String state="等待中",name;
        String id,dir,tree;
        Uri uri;
        volatile Aria aria;
        volatile String engine="";
        volatile boolean active;
        long sampleAt,sampleBytes,speed;
        volatile boolean running,released;
        boolean resumeAfterStop;
        volatile boolean restartUpload;
        void download()throws Exception{
            d.checkDownload();
            boolean builtinPartial=d.spool.exists()&&!d.spoolComplete&&d.spoolTotal>=0;
            if(!builtinPartial&&!d.spoolComplete&&!settings.getBoolean("useBuiltin",false)&&Aria.binary(h).canExecute()){
                synchronized(d.gate){
                    d.checkDownload();
                    if(aria==null){
                        aria=new Aria(h,d);
                        if(d.paused||d.cancelled)aria.stop(d.cancelled);
                    }
                }
                engine="aria2";
                Aria task=aria;
                boolean ok=task.run(id,settings.getInt("threads",4));
                if(task.paused)throw new Drive.Stopped();
                d.checkDownload();
                if(ok){
                    synchronized(d.gate){
                        d.checkDownload();
                        d.saving=true;
                        aria=null;
                    }
                    state="保存中";
                    try(InputStream in=new FileInputStream(task.part)){
                        d.stream(in,Drive.output(resolver,uri),false);
                    }finally{task.clean();}
                    return;
                }
            }
            d.checkDownload();
            if(aria!=null){aria.clean();aria=null;}
            engine="内置分段";
            d.onSaving=()->state="保存中";
            d.download(id,resolver,uri);
        }
        Job(int k,String n){
            kind=k;name=n;d.ticket=h.drive.ticket;d.controlled=true;
            if(k==1)d.spool=new File(h.getCacheDir(),"download-"+UUID.randomUUID()+".part");
        }
        void run(){
            String result;
            try{
                if(d.cancelled)throw new Drive.Stopped();
                if(!(kind==0&&d.paused))state="传输中";
                if(kind==0&&d.paused)state="已暂停";
                if(kind==1){
                    d.checkDownload();
                    if(uri==null){
                        Uri root=Uri.parse(tree);
                        uri=DocumentsContract.createDocument(resolver,DocumentsContract.buildDocumentUriUsingTree(root,DocumentsContract.getTreeDocumentId(root)),
                            "application/octet-stream",name);
                        if(uri==null)throw new Drive.Failure("无法创建文件");
                    }
                    download();
                }else{
                    d.uploadGate();
                    try(Cursor c=resolver.query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
                        if(c==null||!c.moveToFirst())throw new Drive.Failure("无法读取文件");
                        name=c.getString(0);
                        d.expected=c.isNull(1)?-1:c.getLong(1);
                    }
                    if(d.expected<0)try(android.os.ParcelFileDescriptor fd=resolver.openFileDescriptor(uri,"r")){d.expected=fd.getStatSize();}
                    d.resetInterruptedUpload();
                    try(InputStream in=resolver.openInputStream(uri)){
                        if(in==null)throw new IOException();
                        if(restartUpload)d.note="暂停期间连接已断开，已从头重新上传";
                        d.upload(dir,name,d.expected,in);
                    }
                    d.transferred=d.expected;
                }
                result="已完成";
            }catch(Exception e){
                Aria a=aria;
                if(d.cancelled||a!=null&&a.cancelled){
                    result="已取消";
                }else if(kind==0&&e instanceof Drive.UploadDisconnected){
                    restartUpload=true;
                    d.transferred=0;
                    d.note="暂停期间连接已断开，继续后将从头重新上传";
                    result=d.paused?"已暂停":"重新上传";
                }else if(d.paused||a!=null&&a.paused){
                    result="已暂停";
                }else{
                    result="失败 · "+(e instanceof Drive.Failure?e.getMessage():e instanceof SecurityException?"目录权限失效":e.getClass().getSimpleName());
                }
            }
            final String outcome=result;
            if(kind==1&&d.spool!=null&&!d.spoolComplete&&d.spool.exists()&&!outcome.equals("已完成")&&aria==null)
                d.transferred=d.spool.length();
            h.ui.post(()->{
                running=false;released=false;
                if(h.isDestroyed()){
                    d.cleanSpool();
                    if(aria!=null)aria.clean();
                    return;
                }
                String finalState=outcome;
                if(!outcome.equals("已完成")&&(d.cancelled||aria!=null&&aria.cancelled))finalState="已取消";
                state=finalState;
                if(finalState.equals("已取消")||finalState.equals("已完成")){
                    d.cleanSpool();
                    if(aria!=null)aria.clean();
                }
                active=false;count--;
                boolean again=(resumeAfterStop&&finalState.equals("已暂停"))||finalState.equals("重新上传");
                resumeAfterStop=false;
                if(again&&!closed){
                    if(aria!=null)aria.paused=false;
                    state="已暂停";
                    queue(this);
                }
                refresh();pump();
            });
        }
    }
    final Runnable update=this::refresh;
    void refresh(){
        h.ui.removeCallbacks(update);
        h.jobs=new JSONArray();
        for(int i=list.size()-1;i>=0;i--){
            Job j=list.get(i);
            Aria a=j.aria;
            String state=j.state;
            if(j.kind==0&&state.equals("传输中")&&j.d.finishing)state="处理中";
            long speed=a==null||!state.equals("传输中")?0:a.speed;
            if(a==null){
                long now=android.os.SystemClock.elapsedRealtime(),bytes=j.d.transferred;
                if(j.sampleAt==0||!state.equals("传输中")){j.sampleAt=now;j.sampleBytes=bytes;if(!state.equals("传输中"))j.speed=0;}
                else if(now-j.sampleAt>=500){
                    long inst=Math.max(0,bytes-j.sampleBytes)*1000/(now-j.sampleAt);
                    j.speed=j.speed==0?inst:(j.speed*6+inst*4)/10;
                    j.sampleAt=now;j.sampleBytes=bytes;
                }
                speed=state.equals("传输中")?j.speed:0;
            }
            try{h.jobs.put(Drive.args("index",i,"key",j.kind==0?"u"+i:"a"+i,"note",j.d.note,"engine",j.engine,
                "workers",a==null?0:a.workers,"speed",speed,"kind",j.kind,"state",state,"name",j.name,"bytes",j.d.transferred,"total",j.d.expected));}catch(Exception ignored){}
        }
        h.js("transfer("+h.jobs+")");
        if(count>0)h.ui.postDelayed(update,600);
        else if(!scanning&&!h.busy&&h.drive.ticket!=null)h.files();
    }
    void queue(Job job){
        if(job.active||closed)return;
        boolean resume=job.state.equals("已暂停");
        job.active=true;count++;job.d.finishing=false;job.d.saving=false;job.speed=0;job.sampleAt=0;
        job.d.resetControl();
        if(!resume){
            job.d.transferred=0;
            job.restartUpload=false;
            job.d.note="";
            job.d.cleanSpool();
        }else if(job.kind==0){
            job.d.transferred=0;
        }
        if(job.aria!=null){
            job.aria.paused=false;
            if(!resume)job.aria.cancelled=false;
        }
        job.state="等待中";
        pending.add(job);
        pump();
        h.ui.removeCallbacks(update);h.ui.post(update);
    }
    void retry(int i){
        if(i>=0&&i<list.size()&&list.get(i).state.startsWith("失败"))queue(list.get(i));
    }
    void upload(Uri uri,String dir,String name){
        if(uri==null||!"content".equals(uri.getScheme()))return;
        Job j=new Job(0,name);j.uri=uri;j.dir=dir;list.add(j);queue(j);
    }
    void download(String id,String name,Uri uri,long size){
        Job j=new Job(1,name);j.id=id;j.uri=uri;j.tree=path("down");j.d.expected=size;
        list.add(j);queue(j);h.js("kind=1;go(2)");
    }
    void auto(){
        if(!path("sync").isEmpty()&&!scanning&&count==0)start(Uri.parse(path("sync")),"",false);
    }
    void folder(Uri tree){
        if(scanning||count>0){h.hint("请等待传输完成");return;}
        String dest=h.dir();
        h.confirm("上传选中的文件夹及全部子目录至当前目录？",()->start(tree,dest,true));
    }
    void sync(){
        if(path("sync").isEmpty()){pick("sync");return;}
        if(scanning||count>0){h.hint("请等待当前任务完成");return;}
        String dest=h.dir(),label=h.dirs.empty()?"根目录":MainActivity.name(h.dirs.peek());
        Uri tree=Uri.parse(path("sync"));
        h.confirm("将 "+path("syncLabel")+" 及子目录中的文件上传至网盘「"+label+"」？同名同大小跳过，同名不同大小保留副本。",()->start(tree,dest,false));
    }
    void start(Uri tree,String dest,boolean create){
            scanning=true;
            h.js("feedback('正在扫描同步目录…',true)");
            Drive d=new Drive();d.ticket=h.drive.ticket;
            scan.execute(()->{
                int[] stat={0,0};
                String result;
                try{
                    String source=DocumentsContract.getTreeDocumentId(tree),target=dest;
                    if(create){
                        String name=new File(source).getName();
                        try(Cursor c=resolver.query(DocumentsContract.buildDocumentUriUsingTree(tree,source),new String[]{Document.COLUMN_DISPLAY_NAME},null,null,null)){
                            if(c!=null&&c.moveToFirst())name=c.getString(0);
                        }
                        target=d.api("dir/create","parent_id",dest,"name",name).getJSONObject("dir").getString("file_id");
                        if(target.isEmpty())throw new IOException();
                    }
                    walk(tree,source,target,d,new HashSet<>(),stat);
                    result="扫描完成，加入 "+stat[0]+" 项，跳过 "+stat[1]+" 项";
                }catch(Exception e){result="扫描中断，已加入 "+stat[0]+" 项，请检查目录权限或网络";}
                String message=result;
                h.ui.post(()->{if(h.isDestroyed())return;scanning=false;h.message("");h.hint(message);refresh();});
            });
    }
    void walk(Uri tree,String local,String dest,Drive d,Set<String> seen,int[] stat)throws Exception{
        if(!seen.add(local)||Thread.currentThread().isInterrupted())return;
        Map<String,JSONObject> remote=new HashMap<>();
        for(JSONObject f:d.list(dest))remote.put(f.optString("name"),f);
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,local);
        try(Cursor c=resolver.query(children,new String[]{Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE,Document.COLUMN_SIZE},null,null,null)){
            if(c==null)throw new IOException();
            while(c.moveToNext()){
                if(Thread.currentThread().isInterrupted())return;
                String id=c.getString(0),name=c.getString(1);
                JSONObject known=remote.get(name);
                if(Document.MIME_TYPE_DIR.equals(c.getString(2))){
                    if(known!=null&&!MainActivity.folder(known)){stat[1]++;continue;}
                    JSONObject dir=known==null?d.api("dir/create","parent_id",dest,"name",name).getJSONObject("dir"):known;
                    String child=dir.getString("file_id");
                    if(child.isEmpty())throw new IOException();
                    walk(tree,id,child,d,seen,stat);
                }else if(known!=null&&!MainActivity.folder(known)&&!c.isNull(3)&&known.optLong("size",-1)==c.getLong(3))stat[1]++;
                else{
                    Uri file=DocumentsContract.buildDocumentUriUsingTree(tree,id);stat[0]++;
                    h.ui.post(()->{if(!h.isDestroyed())upload(file,dest,name);});
                }
            }
        }
    }
}
