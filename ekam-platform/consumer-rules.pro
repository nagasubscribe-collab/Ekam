# Ekam MVI Platform — Minimal R8 / ProGuard Consumer Rules
#
# Intentional design: NO blanket `-keep class com.ekam.mvi.platform.**` rules.
# This allows R8 full-mode to tree-shake unused platform ports and dev/demo
# implementations (such as LocalDemoEkamHttpClient or DefaultSimulatedAppUpdater)
# out of release APKs.

# Jetpack WorkManager instantiates CoroutineWorker subclasses via reflection.
-keep class com.ekam.mvi.platform.EkamSyncWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Optional ML Kit GenAI / AICore classes may be excluded by consumers who swap EkamOnDeviceAi.
-dontwarn com.google.mlkit.genai.prompt.**
-dontwarn com.google.mlkit.genai.common.**

# OkHttp 4.x references optional JVM TLS providers that do not exist on Android.
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
