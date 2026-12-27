package com.nextv.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import android.util.Log;

import java.nio.charset.Charset;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 云视听极光 {@code com.tv.history.secure.add} extras 解密。
 * <p>
 * 对齐 App 内 {@code q5.a}/{@code ht.i}：{@code encrypt_type=0} 为 AES/ECB/PKCS5Padding，
 * Base64 flags = {@code NO_WRAP | NO_PADDING}；密钥来自云配
 * {@code support_sync_data.encrypt.key}。
 */
final class KtcpHistoryCrypto {
    private static final String TAG = "NexTV/KtcpCrypto";
    private static final String PREFS = "ktcp_history_crypto";
    private static final String KEY_AES = "aes_key";
    /** 默认留空，可由本机配置提供。 */
    private static final String DEFAULT_KEY = BuildConfig.KTCP_HISTORY_KEY;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private KtcpHistoryCrypto() {
    }

    static String key(Context context) {
        if (context == null) {
            return DEFAULT_KEY;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String stored = prefs.getString(KEY_AES, "");
        if (stored != null && stored.length() > 0) {
            return stored;
        }
        return DEFAULT_KEY;
    }

    static void setKey(Context context, String key) {
        if (context == null || key == null) {
            return;
        }
        String trimmed = key.trim();
        if (trimmed.length() != 16 && trimmed.length() != 32) {
            Log.w(TAG, "ignore aes key len=" + trimmed.length());
            return;
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_AES, trimmed)
                .apply();
        Log.i(TAG, "aes key updated len=" + trimmed.length());
    }

    /**
     * 解密字符串字段；失败则原样返回（便于明文广播兼容）。
     *
     * @param encryptType 0=ECB，1=GCM（需 iv）
     */
    static String decrypt(Context context, String cipherText, int encryptType, byte[] iv) {
        if (cipherText == null || cipherText.length() == 0) {
            return "";
        }
        String key = key(context);
        if (key.length() == 0) {
            return cipherText;
        }
        try {
            byte[] keyBytes = key.getBytes(UTF8);
            if (keyBytes.length != 16 && keyBytes.length != 32) {
                return cipherText;
            }
            byte[] raw = Base64.decode(cipherText, Base64.NO_WRAP | Base64.NO_PADDING);
            if (raw == null || raw.length == 0) {
                return cipherText;
            }
            SecretKeySpec spec = new SecretKeySpec(keyBytes, "AES");
            Cipher cipher;
            if (encryptType == 1 && iv != null && iv.length > 0) {
                cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, spec, new IvParameterSpec(iv));
            } else {
                cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
                cipher.init(Cipher.DECRYPT_MODE, spec);
            }
            byte[] plain = cipher.doFinal(raw);
            return plain == null ? cipherText : new String(plain, UTF8);
        } catch (Throwable error) {
            Log.w(TAG, "decrypt fail: " + error.getClass().getSimpleName());
            return cipherText;
        }
    }

    /** 用已知明文校验当前密钥是否匹配本机极光云配（csvideo / video 两包均可）。 */
    static boolean matchesPackageCipher(Context context, String packageCipher) {
        if (packageCipher == null || packageCipher.length() == 0) {
            return false;
        }
        String plain = decrypt(context, packageCipher, 0, null);
        return TvHistoryCatcher.PKG_KTCP_CSVIDEO.equals(plain)
                || TvHistoryCatcher.PKG_KTCP_VIDEO.equals(plain);
    }
}
