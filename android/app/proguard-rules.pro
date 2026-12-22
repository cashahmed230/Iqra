# Tilawa ships its own consumer rules. Keep JNI entry points safe.
-keep class dev.tilawa.** { *; }
-keep class ai.onnxruntime.** { *; }
-dontwarn org.slf4j.**
# Quran Engine JNI looks up ws.quran.qvp classes by name from native code;
# consumer rules only keep QvpNative, which broke page loading in release
# (R8 renamed QvpPage/QvpWord/... and the engine silently fell back to text).
-keep class ws.quran.qvp.** { *; }
