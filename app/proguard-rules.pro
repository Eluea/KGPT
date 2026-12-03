# ============================================================
# KGPT R8 / ProGuard Rules (LSPosed Modern API 102 + Split APK)
# ============================================================

# Keep readable stack traces and preserve cross-split (:app <-> :downloader) binary compatibility
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*

# --- LSPosed Modern API 102 & XposedService ---
-dontwarn io.github.libxposed.**
-keep class io.github.libxposed.** { *; }
-keep public class tn.eluea.kgpt.MainHook {
    public <init>();
    public *;
}
-keep public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
    public *;
}
-keepclassmembers class * implements io.github.libxposed.api.XposedInterface$Hooker {
    public *** intercept(io.github.libxposed.api.XposedInterface$Chain);
}

# --- Cross-Split Entry Points (:app <-> :downloader & Xposed dynamic loader) ---
-keep class tn.eluea.kgpt.core.downloader.** { *; }
-keep class tn.eluea.kgpt.features.downloader.DownloaderBridgeImpl {
    public <init>();
    public *;
}
-keep class tn.eluea.kgpt.hook.YouTubeHook {
    public static void hook(tn.eluea.kgpt.hook.HookManager, java.lang.ClassLoader, java.lang.String);
    *;
}
-keep class tn.eluea.kgpt.hook.** { *; }

# --- IPC Serializable Payloads (InternetService) ---
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}
-keep class tn.eluea.kgpt.core.network.** { *; }

# --- Downloader Split Engines (YoutubeDL / FFmpeg reflection + Jackson + DexKit JNI) ---
-keep class com.yausername.youtubedl_android.** { *; }
-keep class com.yausername.ffmpeg.** { *; }
-keep class com.yausername.common.** { *; }
-dontwarn com.yausername.**

-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
-dontwarn java.beans.**
-dontwarn javax.xml.**
-dontwarn org.w3c.dom.**

-keep class org.luckypray.dexkit.** { *; }
-dontwarn org.luckypray.dexkit.**

# --- Google API Client / Drive Backup (@Key reflection) ---
-keepclassmembers class * {
    @com.google.api.client.util.Key <fields>;
}
-keep class com.google.api.services.drive.model.** { *; }
-dontwarn com.google.api.client.**
-dontwarn org.apache.http.**
-dontwarn com.google.common.**

# --- Lottie ---
-keep class com.airbnb.lottie.** { *; }
-dontwarn com.airbnb.lottie.**
