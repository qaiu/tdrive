package cn.qaiu.pocketdrive;

import android.app.AlertDialog;
import android.hardware.Camera;
import android.view.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

@SuppressWarnings("deprecation")
final class Pairing {
    private static final String ENDPOINT="https://tdrive-pair.qaiu00.workers.dev/send";
    static void scan(MainActivity h){
        if(h.drive.ticket==null)return;
        if(h.checkSelfPermission(android.Manifest.permission.CAMERA)!=0){
            h.requestPermissions(new String[]{android.Manifest.permission.CAMERA},71);return;
        }
        SurfaceView view=new SurfaceView(h);
        FrameLayout box=new FrameLayout(h);
        box.addView(view,-1,h.dp(350));
        AlertDialog dialog=new AlertDialog.Builder(h).setTitle("扫描电脑端 T盘 APP 二维码")
            .setView(box).setNegativeButton("取消",null).create();
        view.getHolder().addCallback(new SurfaceHolder.Callback(){
            Camera camera;
            boolean done;
            public void surfaceCreated(SurfaceHolder holder){
                try{
                    camera=Camera.open();
                    Camera.Parameters params=camera.getParameters();
                    if(params.getSupportedFocusModes().contains("continuous-picture")){
                        params.setFocusMode("continuous-picture");camera.setParameters(params);
                    }
                    Camera.Size size=params.getPreviewSize();
                    camera.setDisplayOrientation(90);
                    camera.setPreviewDisplay(holder);
                    camera.setPreviewCallback((bytes,cam)->{
                        if(done||bytes==null)return;
                        try{
                            int w=size.width,y=size.height;
                            PlanarYUVLuminanceSource src=new PlanarYUVLuminanceSource(bytes,w,y,0,0,w,y,false);
                            String value=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(src))).getText();
                            done=true;
                            dialog.dismiss();confirm(h,value);
                        }catch(ReaderException ignored){}
                    });
                    camera.startPreview();
                }catch(Exception e){dialog.dismiss();h.hint("相机不可用");}
            }
            public void surfaceChanged(SurfaceHolder holder,int f,int w,int height){}
            public void surfaceDestroyed(SurfaceHolder holder){
                done=true;
                if(camera!=null){camera.setPreviewCallback(null);camera.release();camera=null;}
            }
        });
        dialog.show();
    }
    static byte[] hex(String text){
        byte[] out=new byte[text.length()/2];
        for(int i=0;i<out.length;i++)out[i]=(byte)Integer.parseInt(text.substring(i*2,i*2+2),16);
        return out;
    }
    static void confirm(MainActivity h,String value){
        if(!value.matches("tdrive:1:[a-f0-9]{64}:[a-f0-9]{64}:(windows|darwin|linux):[0-9]{10}")){
            h.hint("请在电脑选择 T盘 APP 扫码");return;
        }
        String[] args=value.split(":");
        long end=Long.parseLong(args[5])*1000;
        if(end<System.currentTimeMillis()||end>System.currentTimeMillis()+150000){h.hint("二维码过期或设备时间有误");return;}
        byte[] hash;
        try{hash=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));}
        catch(Exception e){return;}
        String code=String.format(Locale.ROOT,"%02X%02X%02X",hash[0],hash[1],hash[2]);
        EditText input=new EditText(h);input.setHint("输入电脑上的 6 位确认码");input.setSingleLine();
        new AlertDialog.Builder(h).setTitle("授权这台 "+args[4]+" 电脑？")
          .setMessage("仅扫描自己电脑上的二维码。电脑将获得当前网盘授权，可读写和删除文件。两端共享授权，退出手机不会撤销电脑权限。请勿扫描他人发来的二维码。")
          .setView(input).setNegativeButton("取消",null)
          .setPositiveButton("确认共享授权",(dialog,i)->{
              if(!code.equalsIgnoreCase(input.getText().toString().trim())){h.hint("确认码不匹配");return;}
              String ticket=h.drive.ticket;
              if(ticket==null||System.currentTimeMillis()>=end){h.hint("已过期");return;}
              h.task("发送加密授权…",()->{
                  send(ticket,args[2],hex(args[3]));
                  return ()->h.hint("已发送，请在电脑查看登录结果");
              });
          }).show();
    }
    static void send(String ticket,String id,byte[] key)throws Exception{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"));
        c.updateAAD(id.getBytes(StandardCharsets.US_ASCII));
        byte[] body=c.doFinal(ticket.getBytes(StandardCharsets.UTF_8));
        if(c.getIV().length!=12)throw new IOException();
        HttpURLConnection req=(HttpURLConnection)new URL(ENDPOINT).openConnection();
        try{
            req.setInstanceFollowRedirects(false);req.setConnectTimeout(9000);req.setReadTimeout(9000);
            req.setRequestProperty("X-Session",id);
            req.setRequestProperty("Content-Type","application/octet-stream");
            req.setRequestMethod("POST");req.setDoOutput(true);req.setFixedLengthStreamingMode(body.length+12);
            try(OutputStream out=req.getOutputStream()){out.write(c.getIV());out.write(body);}
            if(req.getResponseCode()!=201)throw new Drive.Failure("中转失败，请刷新二维码");
        }finally{req.disconnect();}
    }
}
