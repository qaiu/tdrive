package cn.qaiu.pocketdrive;
import java.net.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;
class UploadTest{
 static final CyclicBarrier all=new CyclicBarrier(3);
 static final Set<String> done=ConcurrentHashMap.newKeySet();
 static class Fake extends HttpURLConnection{
  ByteArrayOutputStream buf=new ByteArrayOutputStream();
  Fake(URL u){super(u);}
  public void connect(){}public void disconnect(){}public boolean usingProxy(){return false;}
  public int getResponseCode(){return 200;}
  public OutputStream getOutputStream(){return buf;}
  public InputStream getInputStream()throws IOException{
   try{
    JSONObject body=new JSONObject(buf.toString("UTF-8"));
    JSONObject result=new JSONObject();
    if(url.getPath().endsWith("/complete")){
     String n=body.getString("task_id");
     assert body.getString("confirm_key").equals("key"+n);
     done.add(n);
    }else{
     String n=body.getString("file_name");
     all.await(4,TimeUnit.SECONDS);
     result=Drive.args("domain","test.myqcloud.com","path","/"+n,"headers",new JSONObject(),"task_id",n,"confirm_key","key"+n);
    }
    return new ByteArrayInputStream(Drive.args("retcode",0,"result",result).toString().getBytes());
   }catch(Exception e){throw new IOException(e);}
  }
 }
 public static void main(String[] args)throws Exception{
  URL.setURLStreamHandlerFactory(p->new URLStreamHandler(){protected URLConnection openConnection(URL u){return new Fake(u);}});
  ExecutorService pool=Executors.newFixedThreadPool(3);
  try{
   List<Future<?>> tasks=new ArrayList<>();
   for(String name:new String[]{"a","b","c"})tasks.add(pool.submit(()->{
    Drive d=new Drive();d.ticket="demo";d.upload("",name,1,new ByteArrayInputStream(name.getBytes()));
    assert d.transferred==1;return null;
   }));
   for(Future<?> task:tasks)task.get();
   assert done.size()==3;
   System.out.println("PASS 3 concurrent upload sessions");
  }finally{pool.shutdownNow();}
 }
}
