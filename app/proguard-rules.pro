# Steam JNI looks up the result class and constructor by their JVM names.
-keep,allowoptimization class steam.client.AuthResult {
    public <init>(boolean,int,java.lang.String,java.lang.String,java.lang.String,java.lang.String,java.lang.String,long,boolean,java.lang.String);
}

-keepclassmembers,allowoptimization class * implements steam.client.AuthCallback {
    public void onAuthResult(steam.client.AuthResult);
}
