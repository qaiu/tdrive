package cn.qaiu.pocketdrive;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.net.HttpURLConnection;
import android.net.Uri;
import org.json.*;

final class Library {
    static String hash(String raw){
        try{
            byte[] bytes=MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder b=new StringBuilder();
            for(byte x:bytes)b.append(String.format(Locale.ROOT,"%02x",x));
            return b.toString();
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    static File disk(MainActivity h,String id){
        File folder=new File(h.getFilesDir(),"offline/"+hash("local:"+h.drive.ticket));
        folder.mkdirs();return new File(folder,hash(id));
    }
    static void copy(InputStream in,File file,long size)throws Exception{
        try(FileOutputStream out=new FileOutputStream(file)){
            byte[] buf=new byte[65536];long count=0;int n;
            while((n=in.read(buf))!=-1){
                count+=n;
                if(count>size||Thread.currentThread().isInterrupted())throw new IOException();
                out.write(buf,0,n);
            }
            if(count!=size)throw new IOException();
        }
    }
    static Object call(MainActivity h,JSONObject q)throws Exception{
        String op=q.getString("op"),id=q.optString("id"),dest=q.optString("dest");
        Drive d=h.drive;
        switch(op){
            case "list":return new JSONArray(d.list(id));
            case "move":d.api("file/move","file_id",id,"dest_dir_id",dest);return true;
            case "copy":d.api("file/copy","src_file_ids",new JSONArray().put(id),"dest_dir_id",dest,"conflict_strategy","rename");return true;
            case "cache":{
                File out=disk(h,id);
                if(q.optBoolean("remove"))return !out.exists()||out.delete();
                File tmp=File.createTempFile("get-",".tmp",out.getParentFile());
                try{
                    HttpURLConnection req=d.content(id);
                    try(InputStream in=req.getInputStream()){
                        if(req.getResponseCode()!=200)throw new IOException();
                        copy(in,tmp,q.getLong("size"));
                    }finally{req.disconnect();}
                    if(!tmp.renameTo(out))throw new IOException();
                }finally{tmp.delete();}
                return true;
            }
            case "archive":{
                try(ZipFile zip=new ZipFile(disk(h,id))){
                    if(zip.size()>3000)throw new Drive.Failure("压缩包超过 3000 项");
                    JSONArray result=new JSONArray();
                    Enumeration<? extends ZipEntry> all=zip.entries();
                    int k=0,index=q.getInt("index");
                    while(all.hasMoreElements()){
                        ZipEntry entry=all.nextElement();int pos=k++;
                        if(entry.isDirectory())continue;
                        if(index<0){result.put(Drive.args("name",entry.getName(),"index",pos,"size",entry.getSize()));continue;}
                        if(index!=pos)continue;
                        String name=new File(entry.getName()).getName();
                        if(name.isEmpty()||name.equals("..")||name.equals(".")||name.contains("\\")||entry.getSize()<0||entry.getSize()>134217728)throw new Drive.Failure("无效条目或超过 128 MB");
                        File temp=File.createTempFile("extract-",".tmp",h.getCacheDir());
                        try{
                            try(InputStream in=zip.getInputStream(entry)){copy(in,temp,entry.getSize());}
                            try(InputStream in=new FileInputStream(temp)){d.upload(dest,name,temp.length(),in);}
                        }finally{temp.delete();}
                        return true;
                    }
                    if(index>=0)throw new IOException();
                    return result;
                }
            }
            default:throw new IOException();
        }
    }
    static void request(MainActivity h,int number,String json){
        int generation=h.epoch;
        h.worker.execute(()->{
            String reply;
            try{
                if(generation!=h.epoch||h.drive.ticket==null)return;
                Object result=call(h,new JSONObject(json));
                reply=Drive.args("result",result).toString();
            }catch(Exception e){
                reply="{\"error\":"+JSONObject.quote(e instanceof Drive.Failure?e.getMessage():"操作失败，请检查网络、文件格式和剩余空间")+"}";
            }
            String call="libraryResult("+number+","+reply+")";
            h.ui.post(()->{if(generation==h.epoch)h.js(call);});
        });
    }
}
