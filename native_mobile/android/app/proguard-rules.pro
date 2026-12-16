# Preserve JNI bridge entrypoints called from liblokal_mobile_core.so
-keep class com.lokal.music.nativeapp.core.LokalCoreBridge {
    native <methods>;
    public static <methods>;
}

# Preserve Media3 service
-keep class com.lokal.music.nativeapp.audio.AudioEngineService { *; }
