# Keep Rust JNI Bridge methods so R8/ProGuard never strips native entry points
-keep class com.purerust.tube.bridge.RustCoreBridge {
    native <methods>;
    public static <methods>;
}

# Keep Media3 / ExoPlayer & OkHttp reflective classes
-keep class androidx.media3.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
