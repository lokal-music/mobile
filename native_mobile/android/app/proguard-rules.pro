# Preserve JNI bridge entrypoints called from liblokal_mobile_core.so
-keep class com.lokal.music.nativeapp.core.LokalCoreBridge {
    native <methods>;
    public static <methods>;
}

# Preserve Media3 service
-keep class com.lokal.music.nativeapp.audio.AudioEngineService { *; }

# Morneye add-on engine: JNI entrypoints and the callbacks Rust makes by name
-keep class com.lokal.music.nativeapp.morneye.MorneyeBridge {
    native <methods>;
    public static <methods>;
}
-keep interface com.lokal.music.nativeapp.morneye.MorneyeEvents { *; }
-keep class * implements com.lokal.music.nativeapp.morneye.MorneyeEvents { *; }

# InnerTubeX & QuickJS native video resolver
-keep class com.metrolist.innertubex.** { *; }
-keep class com.dokar.quickjs.** { *; }
-dontwarn io.ktor.**
-dontwarn org.slf4j.**
