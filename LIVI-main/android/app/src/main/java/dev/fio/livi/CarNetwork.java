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
    private final String alias;

    private CarNetwork(String alias) { this.alias = alias; }
    private static final String RECORD = "profile";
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
            return prefs(context).edit().putString(RECORD, Base64.encodeToString(bytes, Base64.NO_WRAP)).commit();
        } catch (Exception unavailable) {
            return false;
        }
    }

    synchronized String[] read(Context context) {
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
                return new String[]{pair.getString(0), pair.getString(1)};
            } finally { Arrays.fill(data, (byte)0); }
        } catch (Exception unavailable) {
            return null;
        }
    }

    synchronized boolean forget(Context context) {
        try {
            KeyStore store = KeyStore.getInstance(STORE);
            store.load(null);
            store.deleteEntry(alias);
            return prefs(context).edit().remove(RECORD).commit();
        } catch (Exception unavailable) {
            return false;
        }
    }
}
