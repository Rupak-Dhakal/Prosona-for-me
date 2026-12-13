# Room, DataStore, Compose and coroutines ship their own consumer rules.

# sherpa-onnx and piper-phonemize: JNI looks classes, fields and methods up by name (PLAN §3.4 › R8).
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class com.github.csukuangfj.piper.phonemize.** { *; }
# The JNI layer calls back into the Kotlin generation callback (kotlin.jvm.functions.Function1.invoke).
-keep class kotlin.jvm.functions.Function1 { *; }
# ...via GetMethodID(cls, "invoke", "([F)Ljava/lang/Integer;") on the callback's own class, so keep it unrenamed.
-keep class app.dinle.tts.SherpaProgressCallback {
    public java.lang.Integer invoke(float[]);
}

# commons-compress: optional zstd codec we never use (we read only .tar.bz2 and .zip).
-dontwarn com.github.luben.zstd.**

# v1.6 PdfBox-Android: its optional JPEG 2000 codec (com.gemalto.jp2, a separate native library) is not shipped, so
# PDF images in JPX format are skipped; text extraction never needs it. No new .so enters the APK.
-dontwarn com.gemalto.jp2.**
