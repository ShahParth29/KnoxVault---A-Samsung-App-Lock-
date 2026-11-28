# ProGuard / R8 release hardening rules for KnoxVault

# Hide original source file names when debugging attributes are stripped
-renamesourcefileattribute SourceFile

# Strip verbose and debug logging calls in minified release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
}

# Optional drop-in Samsung Knox KPE SDK reflection compatibility
-dontwarn com.samsung.android.knox.**
-keep class com.samsung.android.knox.** { *; }

# Keep DeviceAdminReceiver entrypoint referenced by AndroidManifest
-keep public class com.example.integration.enterprise.KnoxVaultDeviceAdminReceiver {
    public *;
}
