#!/usr/bin/env bash
set -euo pipefail

core_main="ekam-core/src/main/kotlin"
core_test="ekam-core/src/test/kotlin"
core_build="ekam-core/build.gradle.kts"

# Neither production nor test core may retain the superseded command/reducer store model.
if grep -R -n -E 'LegacyEkamStore|SimpleEkamStore|EkamCommand|EffectHandler|EkamRuntimeConfig|NoCommand|NoEffect|fun interface Reducer|data class Transition([<(]|$)' "$core_main" "$core_test"; then
  echo "Superseded command/reducer runtime declarations must be removed from :ekam-core."
  exit 1
fi

# Tooling implementations must depend on core, never the reverse (including test dependencies).
if grep -R -n 'import com\.ekam\.mvi\.inspector' "$core_main" "$core_test"; then
  echo ":ekam-core must not import :ekam-tooling."
  exit 1
fi
if grep -E -n '(^|[[:space:]])(api|implementation|testImplementation)[[:space:]]*\(projects\.ekamTooling\)' "$core_build"; then
  echo ":ekam-core must not depend on :ekam-tooling, including in tests."
  exit 1
fi

# These legacy source and fixture files are intentionally deleted, not retained as migration shims.
legacy_paths=(
  "ekam-core/src/main/kotlin/com/ekam/mvi/core/LegacyEkamStore.kt"
  "ekam-core/src/main/kotlin/com/ekam/mvi/core/SimpleEkamStore.kt"
  "ekam-core/src/test/kotlin/com/ekam/mvi/core/LegacyTestContracts.kt"
  "ekam-core/src/test/kotlin/com/ekam/mvi/core/LegacyEkamStore.kt"
  "ekam-core/src/test/kotlin/com/ekam/mvi/core/SimpleEkamStore.kt"
)
for path in "${legacy_paths[@]}"; do
  [[ ! -e "$path" ]] || { echo "Superseded source/fixture must be deleted: $path"; exit 1; }
done

echo "Core/tooling dependency boundary and clean-break source removal verified."
