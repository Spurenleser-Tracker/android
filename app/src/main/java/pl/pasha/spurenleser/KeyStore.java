package pl.pasha.spurenleser;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class KeyStore {
    private final String alias;
    private final String preferences;
    private final Context context;
    public KeyStore(Context context) { this(context, "spurenleser-ble-secrets-v1", "ble_keys"); }
    public KeyStore(Context context, String alias, String preferences) {
        this.context = context; this.alias = alias; this.preferences = preferences;
    }
    public void remove(String name) {
        context.getSharedPreferences(preferences, Context.MODE_PRIVATE).edit().remove(name).apply();
    }
    private SecretKey key() throws Exception {
        java.security.KeyStore store=java.security.KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if (!store.containsAlias(alias)) {
            KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            return generator.generateKey();
        }
        return (SecretKey)store.getKey(alias,null);
    }
    public void save(String device,String secret) throws Exception {
        if(device.isEmpty()) throw new GeneralSecurityException(context.getString(R.string.no_device_connected));
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());
        cipher.updateAAD(device.getBytes(StandardCharsets.UTF_8));
        String encoded=Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
        if(!context.getSharedPreferences(preferences,Context.MODE_PRIVATE).edit().putString(device,encoded).commit()) throw new GeneralSecurityException(context.getString(R.string.could_not_save_the_phone_key));
    }
    public String load(String device) {
        try {
            String encoded=context.getSharedPreferences(preferences,Context.MODE_PRIVATE).getString(device,null);if(encoded==null)return null;
            String[] parts=encoded.split(":");Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));
            cipher.updateAAD(device.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
        }catch(Exception e){return null;}
    }
}
