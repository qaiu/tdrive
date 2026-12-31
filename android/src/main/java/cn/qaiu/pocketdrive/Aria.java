package cn.qaiu.pocketdrive;

import android.content.Context;
import java.io.*;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/** One private subprocess per transfer. Only stdin carries the signed URL. */
final class Aria {
    static final Pattern PROGRESS=Pattern.compile("(\\d+)B?/(\\d+)B?.*?CN:(\\d+).*?DL:(\\d+)");
    static File binary(Context h){
        return new File(h.getApplicationInfo().nativeLibraryDir,"libaria2c.so");
    }
    static synchronized String certificates(Context h)throws IOException{
        File file=new File(h.getCacheDir(),"mozilla-08.pem");
        if(!file.exists()){
            File tmp=File.createTempFile("cert-",".pem",h.getCacheDir());
            try(InputStream in=h.getAssets().open("engines/ca.pem");OutputStream out=new FileOutputStream(tmp)){
                byte[] b=new byte[32768];int n;
                while((n=in.read(b))!=-1)out.write(b,0,n);
            }
            if(!tmp.renameTo(file))throw new IOException();
        }
        return file.getAbsolutePath();
    }
    final MainActivity h;
    final File part,control;
    final Drive drive;
    volatile Process process;
    volatile boolean paused,cancelled;
    volatile int workers;
    volatile long speed;
    String validator;
    Aria(MainActivity host,Drive drive){
        h=host;this.drive=drive;
        part=new File(h.getCacheDir(),"aria-"+UUID.randomUUID()+".part");
        control=new File(part+".aria2");
    }
    void clean(){part.delete();control.delete();}
    void stop(boolean cancel){
        cancelled|=cancel;paused=true;
        Process p=process;
        if(p!=null)p.destroy();
    }
    boolean run(String id,int threads){
        for(int i=0;i<2&&!paused;i++){
            try{
                if(attempt(id,threads))return true;
            }catch(Exception ignored){
                // Renew through Drive, never forward process logs to the WebView.
            }finally{
                Process p=process;if(p!=null)p.destroy();
                process=null;workers=0;speed=0;
            }
        }
        return false;
    }
    boolean attempt(String id,int threads)throws Exception{
        String url;
        HttpURLConnection link=drive.content(id);
        try{
            if(link.getResponseCode()!=200)return false;
            long total=link.getContentLengthLong();
            if(total>=0 && drive.expected>0 && total!=drive.expected) return false;
            if(total>=0)drive.expected=total;
            String tag=link.getHeaderField("ETag");
            if(tag==null||tag.startsWith("W/"))tag=link.getHeaderField("Last-Modified");
            if(tag==null||!tag.equals(validator)||!control.exists())clean();
            validator=tag;
            url=link.getURL().toString();
            if(url.matches("(?s).*\\s.*"))return false;
        }finally{link.disconnect();}
        if(paused||drive.expected>part.getUsableSpace()+part.length())return false;
        process=new ProcessBuilder(binary(h).getPath(),"--no-conf=true","--no-netrc=true",
            "--enable-rpc=false","--follow-torrent=false","--follow-metalink=false",
            "--input-file=-","--dir="+part.getParent(),"--file-allocation=none","--continue=true",
            "--auto-file-renaming=false","--auto-save-interval=1","--download-result=hide",
            "--min-split-size=1M","--piece-length=1M","--max-connection-per-server="+threads,
            "--split="+threads,"--ca-certificate="+certificates(h),"--check-certificate=true",
            "--connect-timeout=12","--timeout=25","--max-tries=2","--retry-wait=1",
            "--summary-interval=1","--human-readable=false","--enable-color=false",
            "--console-log-level=warn").redirectErrorStream(true).start();
        if(paused)return false;
        try(OutputStream in=process.getOutputStream()){
            in.write((url+"\n  out="+part.getName()+"\n").getBytes(StandardCharsets.UTF_8));
        }
        try(BufferedReader out=new BufferedReader(new InputStreamReader(process.getInputStream()))){
            String line;
            while((line=out.readLine())!=null){
                Matcher m=PROGRESS.matcher(line);
                if(m.find()){
                    drive.transferred=Long.parseLong(m.group(1));
                    workers=Integer.parseInt(m.group(3));
                    speed=Long.parseLong(m.group(4));
                }
            }
        }
        if(process.waitFor()!=0||paused||!part.isFile())return false;
        if(drive.expected>0&&part.length()!=drive.expected){clean();return false;}
        drive.expected=drive.transferred=part.length();
        return true;
    }
}
