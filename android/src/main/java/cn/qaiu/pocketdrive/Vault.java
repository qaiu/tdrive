package cn.qaiu.pocketdrive;

import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

final class Vault {
    private final SharedPreferences prefs;
    Vault(Context ctx){prefs=ctx.getSharedPreferences("private",0);}
    private SecretKey key()throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if(store.containsAlias("drive"))return (SecretKey)store.getKey("drive",null);
        KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder("drive",KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());
        return g.generateKey();
    }
    void save(String value)throws Exception{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,key());
        prefs.edit().putString("data",Base64.encodeToString(c.doFinal(value.getBytes("UTF-8")),2))
            .putString("iv",Base64.encodeToString(c.getIV(),2)).apply();
    }
    String read()throws Exception{
        if(!prefs.contains("data"))return null;
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(prefs.getString("iv",""),2)));
        return new String(c.doFinal(Base64.decode(prefs.getString("data",""),2)),"UTF-8");
    }
    void clear(){prefs.edit().clear().apply();}
}
