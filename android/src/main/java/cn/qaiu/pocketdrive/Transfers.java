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
    final ExecutorService files=Executors.newFixedThreadPool(3);
    final ExecutorService scan=Executors.newSingleThreadExecutor();
    int count;
    boolean scanning;
    final List<Job> list=new ArrayList<>();
    Transfers(MainActivity h){
        this.h=h;resolver=h.getContentResolver();settings=h.getPreferences(0);
    }
    void close(){clearParts();files.shutdownNow();scan.shutdownNow();h.ui.removeCallbacks(update);}
    void clearParts(){
        for(Job j:list)if(j.aria!=null){j.aria.stop(true);j.aria.clean();}
    }
    void control(int i,String action){
        if(i<0||i>=list.size())return;
        Job j=list.get(i);
        if(j.aria==null||j.state.equals("已完成")||j.state.equals("已取消"))return;
        if(action.equals("resume")){
            if(!j.active){j.aria.paused=false;queue(j);}
        }else{
            boolean cancel=action.equals("cancel");
            j.aria.stop(cancel);
            if(!j.active&&cancel)j.aria.clean();
            j.state=cancel?"已取消":"已暂停";
            refresh();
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
        void download()throws Exception{
            if(!settings.getBoolean("useBuiltin",false)&&Aria.binary(h).canExecute()){
                if(aria==null)aria=new Aria(h,d);
                engine="aria2";
                Aria task=aria;
                boolean ok=task.run(id,settings.getInt("threads",4));
                if(task.paused)return;
                if(ok){
                    state="保存中";
                    aria=null;
                    try(InputStream in=new FileInputStream(task.part)){
                        d.stream(in,Drive.output(resolver,uri),false);
                    }finally{task.clean();}
                    return;
                }
            }
            if(aria!=null){aria.clean();aria=null;}
            engine="内置分段";
            d.download(id,resolver,uri);
        }
        Job(int k,String n){kind=k;name=n;d.ticket=h.drive.ticket;}
        void run(){
            try{
                state="传输中";
                if(kind==1){
                    if(uri==null){
                        Uri root=Uri.parse(tree);
                        uri=DocumentsContract.createDocument(resolver,DocumentsContract.buildDocumentUriUsingTree(root,DocumentsContract.getTreeDocumentId(root)),
                            "application/octet-stream",name);
                        if(uri==null)throw new Drive.Failure("无法创建文件");
                    }
                    download();
                }else{
                    try(Cursor c=resolver.query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
                        if(c==null||!c.moveToFirst())throw new Drive.Failure("无法读取文件");
                        name=c.getString(0);
                        d.expected=c.isNull(1)?-1:c.getLong(1);
                    }
                    if(d.expected<0)try(android.os.ParcelFileDescriptor fd=resolver.openFileDescriptor(uri,"r")){d.expected=fd.getStatSize();}
                    try(InputStream in=resolver.openInputStream(uri)){
                        if(in==null)throw new IOException();
                        d.upload(dir,name,d.expected,in);
                    }
                    d.transferred=d.expected;
                }
                state="已完成";
            }catch(Exception e){
                state="失败 · "+(e instanceof Drive.Failure?e.getMessage():e instanceof SecurityException?"目录权限失效":e.getClass().getSimpleName());
            }
            h.ui.post(()->{
                if(h.isDestroyed())return;
                if(aria!=null&&aria.paused){
                    state=aria.cancelled?"已取消":"已暂停";
                    if(aria.cancelled)aria.clean();
                }
                active=false;count--;refresh();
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
            long speed=a==null?0:a.speed;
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
            try{h.jobs.put(Drive.args("index",i,"key",a==null?"":"a"+i,"engine",j.engine,
                "workers",a==null?0:a.workers,"speed",speed,"kind",j.kind,"state",state,"name",j.name,"bytes",j.d.transferred,"total",j.d.expected));}catch(Exception ignored){}
        }
        h.js("transfer("+h.jobs+")");
        if(count>0)h.ui.postDelayed(update,600);
        else if(!scanning&&!h.busy&&h.drive.ticket!=null)h.files();
    }
    void queue(Job job){
        if(job.active)return;job.active=true;count++;job.state="等待中";job.d.transferred=0;job.d.finishing=false;job.speed=0;job.sampleAt=0;
        files.execute(job::run);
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
