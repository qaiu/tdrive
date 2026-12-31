package is.xyz.mpv;

import android.content.Context;
import android.view.Surface;

// JNI names and callback signatures are part of mpv-android's libplayer ABI.
public final class MPVLib {
    static {System.loadLibrary("mpv");System.loadLibrary("player");}
    public static final MPVLib INSTANCE=new MPVLib();
    private MPVLib(){}
    public native void create(Context context);
    public native void init();
    public native void destroy();
    public native void attachSurface(Surface surface);
    public native void detachSurface();
    public native int setOptionString(String key,String value);
    public native void command(String[] args);
    public native String getPropertyString(String key);
    public native void setPropertyString(String key,String value);
    public native Double getPropertyDouble(String key);
    public native Integer getPropertyInt(String key);

    public static volatile int lastEvent;
    public static void event(int id){if(id==7||id==8)lastEvent=id;}
    public static void eventProperty(String key){}
    public static void eventProperty(String key,long value){}
    public static void eventProperty(String key,boolean value){}
    public static void eventProperty(String key,double value){}
    public static void eventProperty(String key,String value){}
    public static void logMessage(String prefix,int level,String message){}
}
