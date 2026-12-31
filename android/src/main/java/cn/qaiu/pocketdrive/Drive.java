package cn.qaiu.pocketdrive;

import android.net.Uri;
import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;

final class Drive {
    static final String HOST="https://drive.tencent.com";
    volatile String nick="",account="",avatar="";
    static String first(JSONObject o,String... keys){
        for(String k:keys)if(!o.isNull(k)&&(o.opt(k) instanceof String||o.opt(k) instanceof Number)){
            String s=o.optString(k).trim();
            if(!s.isEmpty()&&s.length()<=96)return s;
        }
        return "";
    }
    void profile(JSONObject obj){
        JSONObject u=obj;
        for(String key:new String[]{"user_info","user","profile","account_info","userInfo"}){
            if(obj.optJSONObject(key)!=null){u=obj.optJSONObject(key);break;}
        }
        String n=first(u,"nickname","nick_name","nickName","display_name","user_name","displayName");
        if(n.isEmpty()&&u!=obj)n=first(u,"name");
        String uid=first(u,"user_id","uid","userId","uin","open_id","openid");
        String pic=first(u,"avatar","avatar_url","avatarUrl","picture","head_url","headUrl","headimgurl","photo");
        if(pic.startsWith("//"))pic="https:"+pic;
        if(pic.startsWith("https://"))avatar=pic;
        if(!n.isEmpty())nick=n;
        if(!uid.isEmpty())account="•••• "+uid.substring(Math.max(0,uid.length()-4));
    }
    /** Loads nickname and avatar from the open API route user/info (same ticket auth as file/list). */
    void loadProfile(){
        try{
            JSONObject r=api("user/info");
            profile(r);
            for(String key:new String[]{"user_info","userInfo","user","profile","account_info","account","info"}){
                JSONObject o=r.optJSONObject(key);
                if(o!=null){profile(o);JSONObject inner=o.optJSONObject("user_info");if(inner!=null)profile(inner);}
            }
            if(nick.isEmpty()){String n=first(r,"name");if(!n.isEmpty())nick=n;}
        }catch(Exception ignored){}
    }
    static String suffix(JSONObject row){
        if(row.optInt("file_type",0)==0)return "";
        String s=first(row,"ext","file_ext","extension").replaceFirst("^[.]+","").trim();
        if(s.equalsIgnoreCase("folder")||s.matches(".*[/\\\\].*")||s.isEmpty())return "";
        return "."+s;
    }
    static String fullName(JSONObject row){
        String name=row.optString("name"),end=suffix(row);
        return name.toLowerCase(Locale.ROOT).endsWith(end.toLowerCase(Locale.ROOT))?name:name+end;
    }
    volatile String ticket;
    static class Failure extends IOException {
        Failure(String reason){super(reason);}
    }
    static HttpURLConnection open(String address) throws Exception {
        URL url=new URL(address);
        if(!"https".equals(url.getProtocol()) || url.getUserInfo()!=null) throw new Failure("地址无效");
        HttpURLConnection c=(HttpURLConnection)url.openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(15000);
        c.setReadTimeout(45000);
        c.setUseCaches(false);
        return c;
    }
    volatile long transferred;
    /** True once every byte was sent and the server is confirming the upload. */
    volatile boolean finishing;
    void stream(InputStream in,OutputStream out,boolean progress) throws IOException {
        try(InputStream source=in; OutputStream dest=out){
            byte[] block=new byte[65536];
            int n;
            while((n=source.read(block))!=-1){
                if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                dest.write(block,0,n); if(progress) transferred+=n;
            }
        }
    }
    private JSONObject request(String path,String body,boolean oauth) throws Exception {
        HttpURLConnection c=open(HOST+path);
        try {
            c.setRequestProperty("Accept","application/json");
            if(!oauth) c.setRequestProperty("TDheader","mcp_token="+ticket);
            if(body!=null){
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type",oauth?"application/x-www-form-urlencoded":"application/json");
                try(OutputStream out=c.getOutputStream()){out.write(body.getBytes("UTF-8"));}
            }
            int status=c.getResponseCode();
            if(status!=200 && !(oauth && status==400)) throw new Failure("HTTP "+status);
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            stream(status==400?c.getErrorStream():c.getInputStream(),bytes,false);
            JSONObject raw=new JSONObject(bytes.toString("UTF-8"));
            if(oauth) return raw;
            if(raw.getLong("retcode")!=0) throw new Failure("网盘错误 "+raw.getLong("retcode"));
            JSONObject result=raw.getJSONObject("result");
            check(result);
            JSONArray items=result.optJSONArray("items");
            if(items!=null) for(int i=0;i<items.length();i++) check(items.getJSONObject(i));
            return result;
        } finally {c.disconnect();}
    }
    static void check(JSONObject o)throws Exception{
        if(o.optLong("code",0)!=0) throw new Failure("操作失败 "+o.getLong("code"));
    }
    JSONObject auth(String code,String id)throws Exception{
        String form="client_id=tdrive-cli";
        if(code==null) return request("/oauth/v2/device/code",form+
            "&agent_name="+Uri.encode("T盘")+"&device_name=Android&device_id="+Uri.encode(id),true);
        return request("/oauth/v2/device/token",form+"&grant_type="+
            Uri.encode("urn:ietf:params:oauth:grant-type:device_code")+"&device_code="+Uri.encode(code),true);
    }
    static JSONObject args(Object... kv)throws JSONException{
        JSONObject o=new JSONObject();
        for(int i=0;i<kv.length;i+=2)o.put((String)kv[i],kv[i+1]);
        return o;
    }
    JSONObject api(String route,Object... kv)throws Exception{
        return request("/api/open/drive/"+route,args(kv).toString(),false);
    }
    List<JSONObject> list(String dir)throws Exception{
        ArrayList<JSONObject> out=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        String next="";
        do {
            if(!seen.add(next)||seen.size()>500) throw new Failure("分页异常");
            JSONObject page=request("/api/open/drive/file/list?count=20&order_by=modify_time&descending=true&marker="+
                Uri.encode(next)+(dir.isEmpty()?"":"&dir_id="+Uri.encode(dir)),null,false);
            profile(page);
            JSONArray rows=page.optJSONArray("files");
            if(rows!=null)for(int i=0;i<rows.length();i++){
                JSONObject item=rows.getJSONObject(i);
                if(item.getString("file_id").isEmpty())throw new Failure("文件标识无效");
                item.put("name",fullName(item));
                out.add(item);
            }
            if(!page.optBoolean("has_more"))break;
            next=page.getString("next_marker");
        }while(true);
        return out;
    }
    HttpURLConnection content(String id)throws Exception{
        String url=api("file/download","file_id",id).getString("download_url");
        HttpURLConnection c=open(url);
        for(int hops=0;;hops++){
            int status=c.getResponseCode();
            if(status!=301&&status!=302&&status!=303&&status!=307&&status!=308)break;
            String target=c.getHeaderField("Location");
            c.disconnect();
            if(target==null||hops>=6)throw new Failure("下载重定向异常");
            url=new URL(new URL(url),target).toString();
            c=open(url);
        }
        return c;
    }
    byte[] range(String url,long start,long end,long total,String etag)throws Exception{
        HttpURLConnection c=open(url);
        try{
            c.setRequestProperty("Accept-Encoding","identity");
            c.setRequestProperty("Range","bytes="+start+"-"+end);
            if(etag!=null&&!etag.startsWith("W/"))c.setRequestProperty("If-Range",etag);
            String expected="bytes "+start+"-"+end+"/"+total;
            if(c.getResponseCode()!=206||!expected.equalsIgnoreCase(c.getHeaderField("Content-Range")))
                throw new IOException("range");
            byte[] part=new byte[(int)(end-start+1)];
            try(DataInputStream in=new DataInputStream(c.getInputStream())){
                in.readFully(part);
                if(in.read()!=-1)throw new IOException("range length");
            }
            return part;
        }finally{c.disconnect();}
    }
    void chunks(HttpURLConnection c,OutputStream dest,long total)throws Exception{
        final int unit=1024*1024;
        String url=c.getURL().toString(),etag=c.getHeaderField("ETag");
        c.disconnect();
        java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(3);
        ArrayDeque<java.util.concurrent.Future<byte[]>> queue=new ArrayDeque<>();
        try{
            for(long next=0;next<total||!queue.isEmpty();){
                while(next<total&&queue.size()<3){
                    long start=next,end=Math.min(total,next+unit)-1;
                    queue.add(pool.submit(()->range(url,start,end,total,etag)));
                    next=end+1;
                }
                byte[] bytes=queue.remove().get();
                dest.write(bytes);transferred+=bytes.length;
            }
            if(transferred!=total)throw new IOException("size");
        }finally{pool.shutdownNow();}
    }
    volatile long expected=-1;
    void download(String id,android.content.ContentResolver resolver,Uri dest)throws Exception{
        transferred=0;
        HttpURLConnection c=content(id);
        try{
            if(c.getResponseCode()!=200)throw new Failure("下载失败 HTTP "+c.getResponseCode());
            long total=c.getContentLengthLong();
            if(total>=0)expected=total;
            if(total>=4194304){
                try(OutputStream out=output(resolver,dest)){
                    chunks(c,out,total);return;
                }catch(java.util.concurrent.ExecutionException failed){
                    transferred=0;c=content(id);
                    if(c.getResponseCode()!=200)throw new Failure("下载失败 HTTP "+c.getResponseCode());
                }
            }
            try(InputStream in=c.getInputStream()){stream(in,output(resolver,dest),true);}
            if(expected>=0&&transferred!=expected)throw new Failure("下载不完整，请重试");
        }finally{c.disconnect();}
    }
    static OutputStream output(android.content.ContentResolver r,Uri uri)throws Exception{
        try{return r.openOutputStream(uri,"wt");}
        catch(FileNotFoundException e){return r.openOutputStream(uri,"w");}
    }
    void upload(String dir,String name,long size,InputStream in)throws Exception{
        if(size<0)throw new Failure("无法读取文件大小");
        JSONObject start=api("file/upload","parent_dir_id",dir,"file_name",name,"file_size",size,
            "conflict_resolution_strategy","rename","is_multipart",false);
        if(start.optBoolean("is_quick_upload"))return;
        String domain=start.getString("domain"), path=start.getString("path");
        URI url=new URI(domain.contains("://")?domain:"https://"+domain).resolve(path);
        if(!path.startsWith("/") || url.getHost()==null ||
            !url.getHost().matches("(?i).+\\.(myqcloud\\.com|tencentcos\\.cn|data-tencentsmh\\.com)"))
            throw new Failure("存储地址异常");
        HttpURLConnection c=open(url.toASCIIString());
        try {
            c.setRequestMethod("PUT");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(size);
            JSONObject headers=start.getJSONObject("headers");
            for(Iterator<String> it=headers.keys();it.hasNext();){
                String key=it.next();
                if(key.matches("(?i)authorization|content-type|content-md5|x-cos-[a-z0-9-]+"))
                    c.setRequestProperty(key,headers.getString(key));
            }
            stream(in,c.getOutputStream(),true);
            if(c.getResponseCode()/100!=2)throw new Failure("上传失败 HTTP "+c.getResponseCode());
        } finally{c.disconnect();}
        finishing=true;
        api("file/upload/complete","task_id",start.getString("task_id"),"confirm_key",start.getString("confirm_key"));
    }
}
