# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in C:\tools\adt-bundle-windows-x86_64-20131030\sdk/tools/proguard/proguard-android.txt
# You can edit the include path and order by changing the proguardFiles
# directive in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Add any project specific keep options here:

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

#-dontobfuscate

# Steam JNI looks up the result class and constructor by their JVM names.
-keep,allowoptimization class com.winlite.feature.stores.steam.winlitesteam.WinLiteAuthResult {
    public <init>(boolean,int,java.lang.String,java.lang.String,java.lang.String,java.lang.String,java.lang.String,long,boolean,java.lang.String);
}

-keepclassmembers,allowoptimization class * implements com.winlite.feature.stores.steam.winlitesteam.WinLiteAuthCallback {
    public void onAuthResult(com.winlite.feature.stores.steam.winlitesteam.WinLiteAuthResult);
}
