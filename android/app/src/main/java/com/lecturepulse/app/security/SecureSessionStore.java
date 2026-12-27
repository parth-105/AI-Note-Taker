package com.lecturepulse.app.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.crypto.tink.Aead;
import com.google.crypto.tink.KeyTemplates;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.RegistryConfiguration;
import com.google.crypto.tink.aead.AeadConfig;
import com.google.crypto.tink.integration.android.AndroidKeysetManager;

import java.nio.charset.StandardCharsets;

/**
 * Hardware-backed session credential store using Google Tink (AES256_GCM AEAD)
 * and Android Keystore (replaces deprecated EncryptedSharedPreferences).
 */
public final class SecureSessionStore {

    private static final String KEYSET_NAME = "cli_tink_keyset";
    private static final String KEYSET_PREFS = "cli_tink_keyset_prefs";
    private static final String MASTER_KEY_URI = "android-keystore://cli_master_key";
    private static final String DATA_PREFS = "cli_secure_session_v1";

    private static final byte[] AAD_TOKEN = "cli:token".getBytes(StandardCharsets.UTF_8);
    private static final byte[] AAD_USER_ID = "cli:uid".getBytes(StandardCharsets.UTF_8);
    private static final byte[] AAD_NAME = "cli:name".getBytes(StandardCharsets.UTF_8);
    private static final byte[] AAD_EMAIL = "cli:email".getBytes(StandardCharsets.UTF_8);
    private static final byte[] AAD_ROLE = "cli:role".getBytes(StandardCharsets.UTF_8);

    private static final String KEY_TOKEN = "t";
    private static final String KEY_USER_ID = "u";
    private static final String KEY_NAME = "n";
    private static final String KEY_EMAIL = "e";
    private static final String KEY_ROLE = "r";

    private final Context appContext;
    private final SharedPreferences prefs;
    private Aead aead;

    public SecureSessionStore(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(DATA_PREFS, Context.MODE_PRIVATE);
        this.aead = initAeadWithRecovery();
    }

    @Nullable
    private Aead initAeadWithRecovery() {
        try {
            AeadConfig.register();
            return buildAead();
        } catch (Exception firstError) {
            // Keystore key invalidated or corrupted ciphertext: wipe and rebuild cleanly.
            appContext.getSharedPreferences(KEYSET_PREFS, Context.MODE_PRIVATE).edit().clear().apply();
            prefs.edit().clear().apply();
            try {
                return buildAead();
            } catch (Exception secondError) {
                return null;
            }
        }
    }

    private Aead buildAead() throws Exception {
        KeysetHandle handle = new AndroidKeysetManager.Builder()
                .withSharedPref(appContext, KEYSET_NAME, KEYSET_PREFS)
                .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                .withMasterKeyUri(MASTER_KEY_URI)
                .build()
                .getKeysetHandle();
        return handle.getPrimitive(RegistryConfiguration.get(), Aead.class);
    }

    public synchronized void saveSession(@NonNull String token,
                                         @NonNull String userId,
                                         @NonNull String name,
                                         @NonNull String email,
                                         @NonNull String role) {
        if (aead == null) {
            aead = initAeadWithRecovery();
        }
        if (aead == null) {
            return;
        }
        try {
            prefs.edit()
                    .putString(KEY_TOKEN, encrypt(token, AAD_TOKEN))
                    .putString(KEY_USER_ID, encrypt(userId, AAD_USER_ID))
                    .putString(KEY_NAME, encrypt(name, AAD_NAME))
                    .putString(KEY_EMAIL, encrypt(email, AAD_EMAIL))
                    .putString(KEY_ROLE, encrypt(role, AAD_ROLE))
                    .apply();
        } catch (Exception e) {
            clear();
        }
    }

    public synchronized void updateProfile(@NonNull String userId,
                                           @NonNull String name,
                                           @NonNull String email,
                                           @NonNull String role) {
        String token = getToken();
        if (token != null && !token.isEmpty()) {
            saveSession(token, userId, name, email, role);
        }
    }

    @Nullable
    public synchronized String getToken() {
        return decryptKey(KEY_TOKEN, AAD_TOKEN);
    }

    @Nullable
    public synchronized String getUserId() {
        return decryptKey(KEY_USER_ID, AAD_USER_ID);
    }

    @Nullable
    public synchronized String getUserName() {
        return decryptKey(KEY_NAME, AAD_NAME);
    }

    @Nullable
    public synchronized String getUserEmail() {
        return decryptKey(KEY_EMAIL, AAD_EMAIL);
    }

    @Nullable
    public synchronized String getUserRole() {
        return decryptKey(KEY_ROLE, AAD_ROLE);
    }

    public boolean hasToken() {
        String t = getToken();
        return t != null && !t.isEmpty();
    }

    public synchronized void clear() {
        prefs.edit().clear().apply();
    }

    private String encrypt(String plain, byte[] aad) throws Exception {
        byte[] cipher = aead.encrypt(plain.getBytes(StandardCharsets.UTF_8), aad);
        return Base64.encodeToString(cipher, Base64.NO_WRAP);
    }

    @Nullable
    private String decryptKey(String key, byte[] aad) {
        if (aead == null) {
            return null;
        }
        String encoded = prefs.getString(key, null);
        if (encoded == null || encoded.isEmpty()) {
            return null;
        }
        try {
            byte[] cipher = Base64.decode(encoded, Base64.NO_WRAP);
            byte[] plain = aead.decrypt(cipher, aad);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            // Ciphertext tampered or key changed; wipe session safely.
            clear();
            return null;
        }
    }
}
