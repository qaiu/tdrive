package cn.qaiu.pocketdrive;
import java.net.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
class RangeTest{
 static byte[] payload=new byte[5*1024*1024+373];
 static AtomicInteger ranges=new AtomicInteger();
 static boolean fallback;
 static class Fake extends HttpURLConnection{
  int a=0,b=payload.length-1;
  Fake(URL url){super(url);}
  public void connect(){}public void disconnect(){}public boolean usingProxy(){return false;}
  boolean api(){return url.getPath().contains("/api/");}
  public OutputStream getOutputStream(){return new ByteArrayOutputStream();}
  public int getResponseCode(){
   String r=getRequestProperty("Range");
   if(r==null)return 200;
   ranges.incrementAndGet();
   if(fallback)return 200;
   String[] pair=r.substring(6).split("-");
   a=Integer.parseInt(pair[0]);b=Integer.parseInt(pair[1]);return 206;
  }
  public long getContentLengthLong(){return payload.length;}
  public String getHeaderField(String k){return k.equals("Content-Range")?"bytes "+a+"-"+b+"/"+payload.length:null;}
  public InputStream getInputStream(){
   if(api())return new ByteArrayInputStream("{retcode:0,result:{download_url:'https://cdn.example.org/file'}}".getBytes());
   return new ByteArrayInputStream(payload,a,b-a+1);
  }
 }
 public static void main(String[] args)throws Exception{
  URL.setURLStreamHandlerFactory(p->new URLStreamHandler(){protected URLConnection openConnection(URL u){return new Fake(u);}});
  new Random(46).nextBytes(payload);
  for(boolean single:new boolean[]{false,true}){
   fallback=single;ranges.set(0);
   Drive d=new Drive();d.ticket="test";
   android.content.ContentResolver target=new android.content.ContentResolver();
   d.download("file",target,null);
   assert Arrays.equals(payload,target.data.toByteArray());
   assert d.transferred==payload.length;
   assert ranges.get()>0;
   System.out.println("PASS "+(single?"fallback":"ranges")+" "+payload.length);
  }
 }
}
