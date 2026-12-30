package cn.qaiu.pocketdrive;
import java.net.*;
import java.io.*;
import java.util.*;
import org.json.*;
class Test {
 static Queue<String> replies=new ArrayDeque<>();
 static List<Fake> requests=new ArrayList<>();
 static class Fake extends HttpURLConnection {
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();
  Fake(URL url){super(url);requests.add(this);}
  public String getHeaderField(String k){return "https://cdn.example.org/target";}
  public int getResponseCode(){if(url.getPath().equals("/download"))return 302;return replies.element().contains("authorization_pending")?400:200;}
  public void connect(){} public void disconnect(){} public boolean usingProxy(){return false;}
  public OutputStream getOutputStream(){return bytes;}
  public InputStream getInputStream(){return new ByteArrayInputStream(replies.remove().getBytes());}
  public InputStream getErrorStream(){return getInputStream();}
 }
 static void add(String result){replies.add("{retcode:0,result:"+result+"}");}
 public static void main(String[] a)throws Exception{
  URL.setURLStreamHandlerFactory(p->new URLStreamHandler(){protected URLConnection openConnection(URL u){return new Fake(u);}});
  Drive d=new Drive();
  JSONObject file=new JSONObject().put("file_type",100).put("name","report.v2").put("ext"," .pdf ");
  assert Drive.fullName(file).equals("report.v2.pdf");
  assert Drive.fullName(file.put("name","TEST.PDF")).equals("TEST.PDF");
  assert Drive.fullName(file.put("name","file").put("ext","folder")).equals("file");
  assert Drive.fullName(file.put("ext","..")).equals("file");
  assert Drive.fullName(file.put("ext","exe").put("file_type",0)).equals("file");
  assert Drive.fullName(file.put("file_type",100).put("ext",JSONObject.NULL)).equals("file");
  d.profile(new JSONObject("{user_info:{nickname:'测试',uid:'12345678'}}"));
  assert d.nick.equals("测试")&&d.account.equals("•••• 5678");
  System.out.println("PASS file names and profile masking");
  replies.add("{device_code:'abc',user_code:'123'}");
  assert d.auth(null,"test").getString("device_code").equals("abc");
  replies.add("{error:'authorization_pending'}");
  assert d.auth("abc","test").has("error");
  replies.add("{ticket_id:'demo'}");
  d.ticket=d.auth("abc","test").getString("ticket_id");
  add("{files:[{file_id:'a'}],has_more:true,next_marker:'a+b'}");
  add("{files:[{file_id:'b'}]}");
  assert d.list("").size()==2;
  assert requests.get(4).getURL().toString().contains("a%2Bb");
  assert "mcp_token=demo".equals(requests.get(4).getRequestProperty("TDheader"));
  add("{domain:'abc.myqcloud.com',path:'/demo',headers:{Authorization:'signed'},task_id:'a',confirm_key:'b'}");
  add("{}");
  d.upload("","sample",3,new ByteArrayInputStream("abc".getBytes()));
  assert requests.get(6).bytes.toString().equals("abc");
  assert requests.get(6).getRequestProperty("TDheader")==null;
  add("{download_url:'https://abc.myqcloud.com/download'}");
  replies.add("hello");
  android.content.ContentResolver resolver=new android.content.ContentResolver();
  d.download("a",resolver,null);
  assert requests.get(requests.size()-1).getURL().getHost().equals("cdn.example.org");
  assert requests.get(requests.size()-1).getRequestProperty("TDheader")==null;
  assert resolver.data.toString().equals("hello");
  add("{items:[{code:1}]}");
  try{d.api("file/copy");throw new AssertionError();}catch(Drive.Failure expected){}
  System.out.println("PASS auth, pending, ticket, pagination, upload, download, item error");
 }
}
