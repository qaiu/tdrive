package cn.qaiu.pocketdrive;

import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.media.*;
import android.os.*;
import android.util.Base64;
import java.io.*;
import java.net.HttpURLConnection;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

final class Thumb {
    final ExecutorService workers=Executors.newFixedThreadPool(2);
    final android.util.LruCache<String,String> cache=new android.util.LruCache<>(36);
    final Set<String> active=new HashSet<>();
    final MainActivity owner;
    volatile int generation;
    Thumb(MainActivity owner){this.owner=owner;}
    void reset(){generation++;active.clear();}
    void close(){reset();cache.evictAll();workers.shutdownNow();}
    void extra(JSONObject f){
        int g=generation;Drive local=new Drive();local.ticket=owner.drive.ticket;
        workers.execute(()->{
            if(generation!=g)return;
            try{
                String name=f.getString("name").toLowerCase(Locale.ROOT);
                Bitmap b=make(local,f,name.substring(name.lastIndexOf('.')+1),g);
                if(b==null)return;
                ByteArrayOutputStream out=new ByteArrayOutputStream();b.compress(Bitmap.CompressFormat.JPEG,80,out);b.recycle();
                String call="catalogThumb("+JSONObject.quote(f.getString("file_id"))+","+JSONObject.quote(Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP))+")";
                owner.ui.post(()->{if(generation==g)owner.js(call);});
            }catch(Exception ignored){}
        });
    }
    void request(int index){
        if(index<0||index>=owner.data.size()||owner.drive.ticket==null)return;
        JSONObject f=owner.data.get(index);
        String name=f.optString("name").toLowerCase(Locale.ROOT);
        String ext=name.substring(name.lastIndexOf('.')+1);
        if(!ext.matches("jpg|jpeg|png|webp|bmp|gif|heic|heif|avif|pdf|mp4|m4v|mov|mkv|webm|3gp|avi"))return;
        int g=generation;
        String key=f.optString("file_id")+":"+f.optString("modify_time")+":"+f.optString("size");
        String hit=cache.get(key);
        if(hit!=null){send(index,hit);return;}
        if(!active.add(key))return;
        Drive local=new Drive();local.ticket=owner.drive.ticket;
        workers.execute(()->{
            if(g!=generation)return;
            String result="";
            try{
                Bitmap b=make(local,f,ext,g);
                if(b!=null){
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                    b.compress(Bitmap.CompressFormat.JPEG,81,bytes);b.recycle();
                    result=Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP);
                }
            }catch(Exception ignored){}
            String value=result;
            owner.ui.post(()->{
                if(g!=generation)return;
                active.remove(key);
                if(!value.isEmpty()){cache.put(key,value);send(index,value);}
            });
        });
    }
    void send(int index,String value){owner.js("receiveThumb("+index+",'"+value+"')");}
    Bitmap make(Drive d,JSONObject f,String ext,int g)throws Exception{
        boolean video=ext.matches("mp4|m4v|mov|mkv|webm|3gp|avi");
        long limit=16L*1024*1024;
        if(!video&&f.optLong("size")>limit)return null;
        HttpURLConnection c=d.content(f.getString("file_id"));
        File file=null;
        try{
            if(g!=generation||c.getResponseCode()!=200)return null;
            long length=c.getContentLengthLong();
            if(video){
                String url=c.getURL().toString();c.disconnect();
                MediaMetadataRetriever m=new MediaMetadataRetriever();
                try{
                    m.setDataSource(new Ranges(url,length,g));
                    if(Build.VERSION.SDK_INT>=27)return m.getScaledFrameAtTime(1000000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,320,240);
                    return shrink(m.getFrameAtTime(1000000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC));
                }finally{m.release();}
            }
            if(length>limit)return null;
            file=File.createTempFile("cover-",".tmp",owner.getCacheDir());
            try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(file)){
                byte[] buf=new byte[32768];int n;
                while((n=in.read(buf))!=-1){
                    if(g!=generation||(limit-=n)<0)return null;
                    out.write(buf,0,n);
                }
            }
            if(ext.equals("pdf")){
                try(PdfRenderer pdf=new PdfRenderer(ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY));
                    PdfRenderer.Page page=pdf.openPage(0)){
                    float scale=320f/Math.max(page.getWidth(),page.getHeight());
                    Bitmap b=Bitmap.createBitmap(Math.max(1,(int)(page.getWidth()*scale)),Math.max(1,(int)(page.getHeight()*scale)),Bitmap.Config.ARGB_8888);
                    b.eraseColor(Color.WHITE);page.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);return b;
                }
            }
            BitmapFactory.Options opt=new BitmapFactory.Options();opt.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(file.getPath(),opt);opt.inJustDecodeBounds=false;opt.inSampleSize=1;
            while(Math.max(opt.outWidth,opt.outHeight)/opt.inSampleSize>640)opt.inSampleSize*=2;
            return shrink(BitmapFactory.decodeFile(file.getPath(),opt));
        }finally{c.disconnect();if(file!=null)file.delete();}
    }
    static Bitmap shrink(Bitmap b){
        if(b==null)return null;
        float k=320f/Math.max(b.getWidth(),b.getHeight());
        if(k>=1)return b;
        Bitmap small=Bitmap.createScaledBitmap(b,Math.max(1,(int)(b.getWidth()*k)),Math.max(1,(int)(b.getHeight()*k)),true);
        if(small!=b)b.recycle();return small;
    }
    final class Ranges extends MediaDataSource {
        final String url;final long length;final int g;
        int budget=4*1024*1024,requests=28;
        byte[] chunk=new byte[196608];long start=-1;int used;
        Ranges(String url,long length,int g){this.url=url;this.length=length;this.g=g;}
        public long getSize(){return length;}
        public void close(){budget=0;}
        public synchronized int readAt(long pos,byte[] out,int offset,int size)throws IOException{
            if(size==0)return 0;
            if(pos<0||g!=generation||length>=0&&pos>=length)return -1;
            if(start<0||pos<start||pos>=start+used){
                if(budget<=0||--requests<0)return -1;
                HttpURLConnection c=null;
                try{
                    c=Drive.open(url);int wanted=Math.min(chunk.length,budget);
                    c.setRequestProperty("Range","bytes="+pos+"-"+(pos+wanted-1));
                    if(c.getResponseCode()!=206&&!(pos==0&&c.getResponseCode()==200))return -1;
                    start=pos;used=0;
                    try(InputStream in=c.getInputStream()){
                        while(used<wanted&&generation==g){
                            int n=in.read(chunk,used,wanted-used);if(n<0)break;
                            used+=n;budget-=n;
                        }
                    }
                }catch(Exception e){return -1;}finally{if(c!=null)c.disconnect();}
            }
            int at=(int)(pos-start),count=Math.min(size,used-at);
            if(count<=0)return -1;
            System.arraycopy(chunk,at,out,offset,count);return count;
        }
    }
}
