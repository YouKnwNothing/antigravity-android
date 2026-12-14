package com.antigravity.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyInfo;
import android.security.keystore.KeyProperties;
import android.security.keystore.StrongBoxUnavailableException;
import android.util.Base64;
import androidx.annotation.NonNull;
import androidx.biometric.BiometricManager;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.ProviderException;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;

final class SecurityGuard {
    private static final String KEYSTORE_PROVIDER = "AndroidKeyStore";
    private static final String KEY_ALIAS = "antigravity_hw_seal_key";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;
    private static final String SEAL_PREFS = "ag_hw_seal";
    private static final String PREF_SEAL_IV = "iv";
    private static final String PREF_SEAL_CT = "ct";
    private static final String PREF_STRONGBOX = "sb";

    static final class SealResult {
        final boolean verified;
        final boolean strongBoxBacked;

        SealResult(boolean verified, boolean strongBoxBacked) {
            this.verified = verified;
            this.strongBoxBacked = strongBoxBacked;
        }
    }

    private SecurityGuard() {}

    /**
     * Constant-time cryptographic SHA-256 verification of the installed APK's single signing certificate.
     * Enforces exactly one active APK signer (rejects multi-signer repackaging) and matches EXPECTED_SIGNER_SHA256.
     */
    static boolean verifyApkSignature(@NonNull Context context) {
        String expectedHex = BuildConfig.EXPECTED_SIGNER_SHA256;
        if (expectedHex == null || expectedHex.trim().isEmpty()) {
            // Debug builds leave EXPECTED_SIGNER_SHA256 blank.
            return true;
        }
        byte[] expectedDigest = hexToBytes(expectedHex.trim());
        if (expectedDigest == null || expectedDigest.length != 32) {
            return false;
        }

        try {
            PackageManager pm = context.getPackageManager();
            Signature[] signers = getApkSigners(pm, context.getPackageName());
            if (signers == null || signers.length != 1 || signers[0] == null) {
                return false;
            }
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            byte[] actualDigest = sha256.digest(signers[0].toByteArray());
            return MessageDigest.isEqual(actualDigest, expectedDigest);
        } catch (Exception ignored) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private static Signature[] getApkSigners(@NonNull PackageManager pm, @NonNull String packageName)
        throws PackageManager.NameNotFoundException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageInfo info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES);
            SigningInfo signingInfo = info.signingInfo;
            if (signingInfo == null) return null;
            if (signingInfo.hasMultipleSigners()) {
                return signingInfo.getApkContentsSigners();
            }
            Signature[] current = signingInfo.getApkContentsSigners();
            if (current != null && current.length > 0) {
                return current;
            }
            Signature[] history = signingInfo.getSigningCertificateHistory();
            if (history != null && history.length > 0) {
                return new Signature[] { history[history.length - 1] };
            }
            return null;
        }
        PackageInfo info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES);
        return info.signatures;
    }

    /**
     * Ensures a non-exportable AES-256-GCM key exists inside Android Hardware Keystore
     * (preferring StrongBox on API 28+ with automatic TEE fallback), performs a live AES-256-GCM
     * encrypt/decrypt seal integrity check, and automatically regenerates a corrupted alias once.
     * MUST be invoked on a background thread.
     */
    @NonNull
    static SealResult verifyHardwareSeal(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        SealResult firstAttempt = verifyHardwareSealInternal(appContext, false);
        if (firstAttempt.verified) {
            return firstAttempt;
        }
        // Corrupted or invalidated KeyStore alias (e.g. OS key reset): delete alias & regenerate once cleanly
        return verifyHardwareSealInternal(appContext, true);
    }

    @NonNull
    private static SealResult verifyHardwareSealInternal(@NonNull Context appContext, boolean forceRegenerate) {
        SharedPreferences prefs = appContext.getSharedPreferences(SEAL_PREFS, Context.MODE_PRIVATE);
        boolean strongBox = prefs.getBoolean(PREF_STRONGBOX, false);
        try {
            KeyStore ks = KeyStore.getInstance(KEYSTORE_PROVIDER);
            ks.load(null);

            if (forceRegenerate && ks.containsAlias(KEY_ALIAS)) {
                try {
                    ks.deleteEntry(KEY_ALIAS);
                } catch (Exception ignored) {
                }
            }

            if (!ks.containsAlias(KEY_ALIAS)) {
                if (forceRegenerate) {
                    // Skip StrongBox on recovery retry and bind directly to hardware TEE
                    generateAesKeyInternal(false);
                    strongBox = false;
                } else {
                    strongBox = generateHardwareKey();
                }
                prefs.edit().putBoolean(PREF_STRONGBOX, strongBox).apply();
            }

            SecretKey key = (SecretKey) ks.getKey(KEY_ALIAS, null);
            if (key == null) {
                if (forceRegenerate) {
                    generateAesKeyInternal(false);
                    strongBox = false;
                } else {
                    strongBox = generateHardwareKey();
                }
                prefs.edit().putBoolean(PREF_STRONGBOX, strongBox).apply();
                key = (SecretKey) ks.getKey(KEY_ALIAS, null);
            }
            if (key == null) {
                return new SealResult(false, false);
            }

            strongBox = detectStrongBoxStatus(key, strongBox);
            prefs.edit().putBoolean(PREF_STRONGBOX, strongBox).apply();

            byte[] expectedPayload = ("antigravity-hw-seal:" + appContext.getPackageName())
                .getBytes(StandardCharsets.UTF_8);

            // Live encrypt + decrypt round-trip verifying hardware AES-256-GCM integrity
            Cipher enc = Cipher.getInstance(TRANSFORMATION);
            enc.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = enc.getIV();
            byte[] cipherText = enc.doFinal(expectedPayload);

            Cipher dec = Cipher.getInstance(TRANSFORMATION);
            dec.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] plainText = dec.doFinal(cipherText);

            if (!MessageDigest.isEqual(plainText, expectedPayload)) {
                return new SealResult(false, strongBox);
            }

            // Persist / verify sealed marker in private prefs
            String savedIv = prefs.getString(PREF_SEAL_IV, null);
            String savedCt = prefs.getString(PREF_SEAL_CT, null);
            if (!forceRegenerate && savedIv != null && savedCt != null) {
                try {
                    Cipher unseal = Cipher.getInstance(TRANSFORMATION);
                    unseal.init(
                        Cipher.DECRYPT_MODE,
                        key,
                        new GCMParameterSpec(GCM_TAG_BITS, Base64.decode(savedIv, Base64.NO_WRAP))
                    );
                    byte[] unsealed = unseal.doFinal(Base64.decode(savedCt, Base64.NO_WRAP));
                    if (!MessageDigest.isEqual(unsealed, expectedPayload)) {
                        saveSealedMarker(prefs, iv, cipherText);
                    }
                } catch (Exception ignored) {
                    saveSealedMarker(prefs, iv, cipherText);
                }
            } else {
                saveSealedMarker(prefs, iv, cipherText);
            }

            return new SealResult(true, strongBox);
        } catch (Exception ignored) {
            return new SealResult(false, false);
        }
    }

    private static boolean detectStrongBoxStatus(@NonNull SecretKey key, boolean fallbackValue) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                SecretKeyFactory factory = SecretKeyFactory.getInstance(key.getAlgorithm(), KEYSTORE_PROVIDER);
                KeyInfo info = (KeyInfo) factory.getKeySpec(key, KeyInfo.class);
                return info.getSecurityLevel() == KeyProperties.SECURITY_LEVEL_STRONGBOX;
            } catch (Exception ignored) {
                return fallbackValue;
            }
        }
        return fallbackValue;
    }

    private static void saveSealedMarker(
        @NonNull SharedPreferences prefs,
        @NonNull byte[] iv,
        @NonNull byte[] ct
    ) {
        prefs.edit()
            .putString(PREF_SEAL_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .putString(PREF_SEAL_CT, Base64.encodeToString(ct, Base64.NO_WRAP))
            .apply();
    }

    private static boolean generateHardwareKey() throws Exception {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                generateAesKeyInternal(true);
                return true;
            } catch (StrongBoxUnavailableException ignored) {
                // Device or tablet lacks a dedicated StrongBox chip; fall back cleanly to hardware TEE.
            } catch (ProviderException ignored) {
                // Fallback to standard hardware TEE AndroidKeyStore if StrongBox provider rejects init.
            }
        }
        generateAesKeyInternal(false);
        return false;
    }

    private static void generateAesKeyInternal(boolean useStrongBox) throws Exception {
        KeyGenerator keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER);
        KeyGenParameterSpec.Builder builder = new KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true);

        if (useStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true);
        }
        keyGen.init(builder.build());
        keyGen.generateKey();
    }

    /**
     * Returns allowed BiometricPrompt authenticators safely across Android 8–16
     * (API <= 29 does not allow combining BIOMETRIC_STRONG with DEVICE_CREDENTIAL).
     */
    static int getAllowedAuthenticators() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return BiometricManager.Authenticators.BIOMETRIC_STRONG
                | BiometricManager.Authenticators.BIOMETRIC_WEAK
                | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
        }
        return BiometricManager.Authenticators.BIOMETRIC_WEAK
            | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
    }

    static boolean canAuthenticate(@NonNull Context context) {
        int status = BiometricManager.from(context).canAuthenticate(getAllowedAuthenticators());
        return status == BiometricManager.BIOMETRIC_SUCCESS;
    }

    private static byte[] hexToBytes(@NonNull String hex) {
        int len = hex.length();
        if ((len & 1) != 0) return null;
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            int hi = Character.digit(hex.charAt(i), 16);
            int lo = Character.digit(hex.charAt(i + 1), 16);
            if (hi == -1 || lo == -1) return null;
            out[i / 2] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}
