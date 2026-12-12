# Ekam MVI Android — Minimal R8 / ProGuard Consumer Rules
#
# Intentional design: NO blanket `-keep` rules on `EkamState`, `EkamRoute`, or
# `com.ekam.mvi.android.**`.
# - Process-death persistence uses explicit primitive maps via `StateSaver` (zero reflection).
# - Call `EkamRuntimeConfig.configure(isDebug = BuildConfig.DEBUG)` in Application.onCreate()
#   so release builds disable Inspector & StrictMode and allow R8 full-mode to shrink and
#   obfuscate all feature states, intents, commands, and unused helpers freely.

# Keep ViewModel subclass constructors in case reflection-based ViewModelProvider factories are used.
-keepclassmembers class * extends com.ekam.mvi.android.EkamViewModel {
    public <init>(...);
}
