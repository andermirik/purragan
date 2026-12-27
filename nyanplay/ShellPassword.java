package dev.univ.nyanplay;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class ShellPassword {
    private static final String ALIAS="nyanplay-shell-password";
    private final SharedPreferences prefs;
    private String candidate;
    boolean unavailable;

    ShellPassword(Context context) {
        prefs=context.getSharedPreferences(ALIAS,Context.MODE_PRIVATE);
    }

    boolean saved() { return prefs.contains("sealed"); }
    void forget() { prefs.edit().remove("sealed").apply(); }

    private SecretKey key(boolean create) throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if(!create || store.containsAlias(ALIAS)) return (SecretKey)store.getKey(ALIAS,null);
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    byte[] read() {
        try {
            byte[] data=Base64.decode(prefs.getString("sealed",""),Base64.NO_WRAP);
            return open(key(false),data);
        } catch(Exception error) { unavailable=true; return null; }
    }

    void stage(byte[] line) {
        try {
            candidate=Base64.encodeToString(seal(key(true),line),Base64.NO_WRAP);
        } catch(Exception error) { unavailable=true; }
    }

    void confirm() {
        if(candidate!=null) prefs.edit().putString("sealed",candidate).apply();
    }

    static byte[] seal(SecretKey key,byte[] line) throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key);
        byte[] iv=cipher.getIV();
        if(iv.length!=12) throw new java.security.GeneralSecurityException();
        byte[] sealed=cipher.doFinal(line);
        return java.nio.ByteBuffer.allocate(iv.length+sealed.length).put(iv).put(sealed).array();
    }

    static byte[] open(SecretKey key,byte[] data) throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,data,0,12));
        return cipher.doFinal(data,12,data.length-12);
    }
}
