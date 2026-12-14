# Keep only Android Manifest entry points
-keep public class com.antigravity.browser.AntigravityApp {
    public <init>();
}
-keep public class com.antigravity.browser.MainActivity {
    public <init>();
}
-keep public class com.antigravity.browser.NotificationDismissReceiver {
    public <init>();
}
-keep class androidx.core.content.FileProvider { *; }

# Keep AndroidX Biometric Fragment & ViewModel classes so saved Fragment state survives in-place APK upgrades
-keep class androidx.biometric.BiometricFragment { *; }
-keep class androidx.biometric.FingerprintDialogFragment { *; }
-keep class androidx.biometric.BiometricViewModel { *; }

# Keep Mozilla GeckoView & JNI bridge classes required at runtime
-keep class org.mozilla.geckoview.** { *; }
-keep class org.mozilla.gecko.** { *; }
-dontwarn org.mozilla.**

# Aggressive R8 obfuscation & source/debug metadata stripping
-repackageclasses 'o'
-allowaccessmodification
-renamesourcefileattribute SourceFile
-keepattributes Signature,InnerClasses,EnclosingMethod

# Strip debug/verbose/info/warn logs from release bytecode
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
}
