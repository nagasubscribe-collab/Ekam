# Ekam MVI Core — R8 Full-Mode Compatible Library Rules
#
# `:ekam-core` is 100% reflection-free in release builds when
# `EkamRuntimeConfig.configure(isDebug = BuildConfig.DEBUG)` is set.
# No `-keep` rules are required; R8 may freely shrink, inline, and obfuscate
# all EkamState, EkamIntent, EkamCommand, and EkamEffect types.
