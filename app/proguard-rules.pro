# JNI exports use Java package, class and method names.
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# C++ looks these methods up by name, including private Kotlin callbacks.
-keepclassmembers class runtime.wine.WineRequestHandler {
    byte[] dispatch(int, byte[]);
}
-keepclassmembers class runtime.x11.NativeX11View {
    void onNativeWindowMapped(int, java.lang.String, boolean);
}
-keepclassmembers class storage.NativeArchive {
    byte[] map(byte[], long);
    boolean include(byte[]);
}
-keepclassmembers class storage.NativeFiles {
    void copied(byte[]);
}
-keepclassmembers class storage.NativeFileIndex {
    static boolean matchesUnicode(byte[], java.lang.String);
}
-keepclassmembers class components.offline.PrefixPlacer {
    static boolean sameName(byte[], byte[]);
}
-keepclassmembers class storage.network.Downloader$Transfer {
    java.io.InputStream open(int);
    long length();
    boolean canceled();
    void progress(int);
}

# Native PE parsing calls the erased Object-returning bridge methods.
-keep interface storage.windows.NativePe$Decoder { *; }
-keepclassmembers class * implements storage.windows.NativePe$Decoder {
    *** png(byte[]);
    *** argb(int[], int, int);
}

# Rust constructs AuthResult and dispatches to Kotlin callbacks, including SAMs.
-keep class steam.client.AuthResult { <init>(...); }
-keep interface steam.client.* { *; }
-keepclassmembers class * implements steam.client.* {
    public void onAuthResult(...);
    public void onQrChallengeUrl(...);
    public void onLibraryChanged(...);
    public void onPrepareResult(...);
    public void onStateChanged(...);
    public void onClientMessage(...);
    public void onDepotsResolved(...);
    public void onProgress(...);
    public void onComplete(...);
    public java.util.concurrent.CompletableFuture acceptDeviceConfirmation(...);
    public java.util.concurrent.CompletableFuture getDeviceCode(...);
    public java.util.concurrent.CompletableFuture getEmailCode(...);
}

# Retrofit reads parameter annotations and generic response types at runtime.
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault
-keep interface steam.artwork.SteamGridDBApi { *; }
-keep,allowoptimization,allowobfuscation interface retrofit2.Call
-keep,allowoptimization,allowobfuscation class retrofit2.Response
-keep class steam.artwork.SteamGrid*Response** {
    <init>();
    @com.google.gson.annotations.SerializedName <fields>;
}
