// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;

final class CarNetwork {
    private static final String STORE = "AndroidKeyStore";
    static final CarNetwork CAR = new CarNetwork("nyanplay.car.network.v1");
    static final CarNetwork PHONE = new CarNetwork("nyanplay.phone.network.v1");
    static final CarNetwork INTERNET = new CarNetwork("nyanplay.internet.network.v1");
    private final String alias;

    // Existing installations can reuse the phone's network until a separate
    // internet profile is chosen. Do not copy it or fall back on a read error.
    static CarNetwork forJoin(Context context,boolean internet) {
        return internet && INTERNET.prefs(context).getString(RECORD,null)!=null ? INTERNET : PHONE;
    }

    private CarNetwork(String alias) { this.alias = alias; }
    private static final String RECORD = "profile";
    private static final String LINK_NAME = "use_car_ssid_for_bluetooth";

    synchronized boolean linked(Context context) {
        return this==CAR && prefs(context).getBoolean(LINK_NAME,false);
    }

    synchronized boolean link(Context context,boolean enabled) {
        if(this!=CAR)return false;
        boolean old=linked(context);
        if(old==enabled)return true;
        SharedPreferences store=prefs(context);
        if(store.edit().putBoolean(LINK_NAME,enabled).commit())return true;
        // A failed commit can still change the in-memory preferences.
        store.edit().putBoolean(LINK_NAME,old).apply();
        return false;
    }
    private static final String MODE = "AES/GCM/NoPadding";

    private SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(alias, Context.MODE_PRIVATE);
    }

    private SecretKey key(boolean create) throws Exception {
        KeyStore store = KeyStore.getInstance(STORE);
        store.load(null);
        SecretKey existing = (SecretKey) store.getKey(alias, null);
        if (existing != null || !create) return existing;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
        generator.init(new KeyGenParameterSpec.Builder(alias,
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build());
        return generator.generateKey();
    }

    synchronized boolean save(Context context, String ssid, String password) {
        try {
            Cipher cipher = Cipher.getInstance(MODE);
            cipher.init(Cipher.ENCRYPT_MODE, key(true));
            byte[] iv = cipher.getIV();
            if (iv.length != 12) return false;
            byte[] input = new JSONArray().put(ssid).put(password).toString().getBytes(StandardCharsets.UTF_8);
            byte[] ciphertext;
            try { ciphertext = cipher.doFinal(input); }
            finally { Arrays.fill(input, (byte)0); }
            byte[] bytes = Arrays.copyOf(iv, iv.length + ciphertext.length);
            System.arraycopy(ciphertext, 0, bytes, iv.length, ciphertext.length);
            if(!storeRecord(context,Base64.encodeToString(bytes,Base64.NO_WRAP)))return false;
            if(this==CAR)knownSsid=ssid;
            return true;
        } catch (Exception unavailable) {
            return false;
        }
    }

    synchronized boolean storeRecord(Context context,String encoded) {
        SharedPreferences store=prefs(context);
        String previous=store.getString(RECORD,null);
        if(store.edit().putString(RECORD,encoded).commit()) {
            knownSsid=null;
            revision++;
            return true;
        }
        store.edit().putString(RECORD,previous).apply();
        return false;
    }

    // Only keep the public name in memory. A Bluetooth check after a profile
    // refresh need not decrypt the password again.
    private String knownSsid;
    // Workers can discard an older cache update without decrypting a second
    // time or holding the receiver lock across a KeyStore operation.
    private volatile long revision;
    long revision(){return revision;}

    synchronized String savedName(Context context) {
        if(this==CAR && knownSsid==null)read(context);
        return knownSsid;
    }

    synchronized String[] read(Context context) {
        knownSsid=null;
        try {
            String saved = prefs(context).getString(RECORD, null);
            if (saved == null) return null;
            byte[] bytes = Base64.decode(saved, Base64.NO_WRAP);
            if (bytes.length <= 28) return null;
            SecretKey secret = key(false);
            if (secret == null) return null;
            Cipher cipher = Cipher.getInstance(MODE);
            cipher.init(Cipher.DECRYPT_MODE, secret, new GCMParameterSpec(128, bytes, 0, 12));
            byte[] data = cipher.doFinal(bytes, 12, bytes.length - 12);
            try {
                JSONArray pair = new JSONArray(new String(data, StandardCharsets.UTF_8));
                String[] result={pair.getString(0),pair.getString(1)};
                if(this==CAR)knownSsid=result[0];
                return result;
            } finally { Arrays.fill(data, (byte)0); }
        } catch (Exception unavailable) {
            return null;
        }
    }

    synchronized boolean forget(Context context) {
        knownSsid=null;
        try {
            KeyStore store = KeyStore.getInstance(STORE);
            store.load(null);
            store.deleteEntry(alias);
            boolean removed=prefs(context).edit().remove(RECORD).remove(LINK_NAME).commit();
            if(removed)revision++;
            return removed;
        } catch (Exception unavailable) {
            return false;
        }
    }
}
