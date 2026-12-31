package cn.qaiu.pocketdrive;

import android.app.AlertDialog;
import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import android.widget.TextView;
import java.io.*;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONObject;

public class ExternalOpen extends ContentProvider {
    static volatile boolean opening;

    static String extension(String name){
        int dot=name.lastIndexOf('.');
        return dot<0?"":name.substring(dot+1).toLowerCase(Locale.ROOT);
    }
    static String mime(String name){
        String ext=extension(name);
        switch(ext){
            case "apk":return "application/vnd.android.package-archive";
            case "mkv":return "video/x-matroska";
            case "mov":return "video/quicktime";
            case "avi":return "video/x-msvideo";
            case "m2ts":case "mts":return "video/mp2t";
            case "opus":return "audio/ogg";
            case "flac":return "audio/flac";
            case "heic":case "heif":return "image/heif";
            case "avif":return "image/avif";
            case "md":case "log":case "srt":return "text/plain";
            case "svg":return "image/svg+xml";
            default:
                String m=MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                return m==null?"application/octet-stream":m;
        }
    }
    static String safe(String name){
        StringBuilder cleaned=new StringBuilder();
        for(int i=0;i<name.length();i++){
            char ch=name.charAt(i);
            cleaned.append(ch<32||ch==127||"/<>:|?*".indexOf(ch)>=0||ch==92||ch==34?'_':ch);
        }
        String n=cleaned.toString();
        if(n.isEmpty()||n.equals(".")||n.equals(".."))n="file";
        while(n.getBytes(StandardCharsets.UTF_8).length>200){
            int dot=n.lastIndexOf('.');
            if(dot>0&&n.length()-dot<16)n=n.substring(0,dot-1)+n.substring(dot);
            else n=n.substring(0,n.length()-1);
        }
        return n;
    }
    static void delete(File f){
        File[] children=f.listFiles();
        if(children!=null)for(File c:children)delete(c);
        f.delete();
    }

    static void start(MainActivity h,JSONObject row){
        if(row==null||h.drive.ticket==null)return;
        if(opening){h.hint("正在准备另一个文件，请稍候");return;}
        opening=true;
        final String ticket=h.drive.ticket;
        final String id=MainActivity.id(row);
        final String name=safe(MainActivity.name(row));
        final boolean offline=row.optBoolean("offline");
        final Drive d=new Drive();d.ticket=ticket;

        final class State {
            volatile boolean cancelled;
            volatile HttpURLConnection connection;
            boolean finished;
        }
        final State st=new State();
        TextView label=new TextView(h);
        label.setPadding(h.dp(24),h.dp(16),h.dp(24),h.dp(8));
        label.setText("正在准备文件…");
        AlertDialog dialog=new AlertDialog.Builder(h).setTitle(MainActivity.name(row)).setView(label)
            .setNegativeButton("取消",(x,w)->{}).create();
        dialog.setOnDismissListener(x->{
            if(!st.finished){
                st.cancelled=true;
                HttpURLConnection c=st.connection;
                if(c!=null)Drive.disconnectLater(Collections.singletonList(c));
            }
            opening=false;
        });
        dialog.show();

        new Thread(()->{
            File result=null, part=null;
            String error=null;
            try{
                File base=new File(h.getCacheDir(),"external");
                base.mkdirs();
                long now=System.currentTimeMillis();
                File[] old=base.listFiles();
                if(old!=null)for(File f:old)if(now-f.lastModified()>24L*60*60*1000)delete(f);
                String key=Library.hash(ticket+":"+id+":"+name+":"+row.optLong("size",-1)+":"+row.optString("modify_time"));
                File folder=new File(base,key);
                folder.mkdirs();
                File dest=new File(folder,name);
                if(dest.isFile()){
                    folder.setLastModified(now);
                    result=dest;
                }else{
                    part=new File(folder,".incoming-"+UUID.randomUUID());
                    File local=offline?Library.disk(h,id):null;
                    InputStream input;
                    long expected;
                    if(local!=null&&local.isFile()){
                        input=new FileInputStream(local);expected=local.length();
                    }else{
                        if(offline)throw new Drive.Failure("离线副本不存在，请刷新后重试");
                        HttpURLConnection c=d.content(id);
                        st.connection=c;
                        if(c.getResponseCode()!=200)throw new Drive.Failure("读取失败 HTTP "+c.getResponseCode());
                        expected=c.getContentLengthLong();
                        input=c.getInputStream();
                    }
                    long total=0,last=0;
                    try(InputStream in=input;OutputStream out=new FileOutputStream(part)){
                        byte[] b=new byte[65536];int n;
                        while((n=in.read(b))!=-1){
                            if(st.cancelled)throw new InterruptedIOException();
                            out.write(b,0,n);total+=n;
                            if(System.currentTimeMillis()-last>250){
                                last=System.currentTimeMillis();
                                final String progress=expected>0?(total*100/expected)+"%":(total/1024)+" KB";
                                h.ui.post(()->{if(!st.cancelled)label.setText("正在准备文件… "+progress);});
                            }
                        }
                    }
                    if(st.cancelled)throw new InterruptedIOException();
                    if(expected>=0&&total!=expected)throw new Drive.Failure("文件下载不完整，请重试");
                    if(!part.renameTo(dest))throw new IOException("rename");
                    result=dest;
                }
            }catch(Exception e){
                error=e instanceof Drive.Failure?e.getMessage():"无法打开文件，请检查网络或剩余空间";
            }finally{
                if(part!=null)part.delete();
                if(st.connection!=null)st.connection.disconnect();
            }
            final File file=result;final String failure=error;
            h.ui.post(()->{
                if(st.cancelled||h.isDestroyed())return;
                st.finished=true;
                dialog.dismiss();
                if(!ticket.equals(h.drive.ticket))return;
                if(file==null){h.hint(failure==null?"无法打开文件":failure);return;}
                launch(h,file);
            });
        },"open-external").start();
    }

    static void launch(MainActivity h,File file){
        Uri uri=new Uri.Builder().scheme("content").authority(h.getPackageName()+".files")
            .appendPath(file.getParentFile().getName()).appendPath(file.getName()).build();
        Intent view=new Intent(Intent.ACTION_VIEW);
        view.setDataAndType(uri,mime(file.getName()));
        view.setClipData(ClipData.newRawUri(file.getName(),uri));
        view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser=Intent.createChooser(view,"用其他应用打开");
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{h.startActivity(chooser);}
        catch(ActivityNotFoundException e){h.hint("没有可打开此文件的应用");}
        catch(Exception e){h.hint("无法用其他应用打开此文件");}
    }

    File resolve(Uri uri)throws FileNotFoundException{
        try{
            List<String> parts=uri.getPathSegments();
            if(parts.size()!=2||!parts.get(0).matches("[0-9a-f]{64}"))throw new IOException();
            File base=new File(getContext().getCacheDir(),"external").getCanonicalFile();
            File f=new File(new File(base,parts.get(0)),parts.get(1)).getCanonicalFile();
            if(!f.getParentFile().getParentFile().equals(base)||!f.getParentFile().getName().equals(parts.get(0))||!f.isFile())
                throw new IOException();
            return f;
        }catch(IOException|RuntimeException e){throw new FileNotFoundException("File unavailable");}
    }
    @Override public boolean onCreate(){return true;}
    @Override public String getType(Uri uri){
        try{return mime(resolve(uri).getName());}
        catch(FileNotFoundException e){return null;}
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){
        try{
            File f=resolve(uri);
            String[] cols=projection!=null?projection:new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
            MatrixCursor c=new MatrixCursor(cols);
            Object[] values=new Object[cols.length];
            for(int i=0;i<cols.length;i++){
                if(OpenableColumns.DISPLAY_NAME.equals(cols[i]))values[i]=f.getName();
                else if(OpenableColumns.SIZE.equals(cols[i]))values[i]=f.length();
            }
            c.addRow(values);
            return c;
        }catch(FileNotFoundException e){return null;}
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new FileNotFoundException("Read only");
        return ParcelFileDescriptor.open(resolve(uri),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String selection,String[] args){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues values,String selection,String[] args){throw new UnsupportedOperationException();}
}
