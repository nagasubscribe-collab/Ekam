# Ekam MVI Android Consumer ProGuard / R8 Rules
-keep class com.ekam.mvi.android.** { *; }
-keep class * implements com.ekam.mvi.core.EkamState { *; }
-keep class * implements com.ekam.mvi.platform.EkamRoute { *; }
