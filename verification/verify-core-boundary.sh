#!/usr/bin/env bash
set -euo pipefail

core_main="ekam-core/src/main/kotlin"
core_build="ekam-core/build.gradle.kts"

# The production core must not ship the superseded command/reducer runtime or legacy store.
if grep -R -n -E 'LegacyEkamStore|SimpleEkamStore|EkamCommand|EffectHandler|EkamRuntimeConfig|NoCommand|NoEffect|fun interface Reducer|data class Transition([<(]|$)' "$core_main"; then
  echo "Legacy runtime declarations must remain in the core test source set, not production core."
  exit 1
fi

# Tooling implementations must depend on core, never the reverse.
if grep -R -n 'import com\.ekam\.mvi\.inspector' "$core_main"; then
  echo "Production :ekam-core must not import :ekam-tooling."
  exit 1
fi
if grep -E -n '(^|[[:space:]])(api|implementation)[[:space:]]*\(projects\.ekamTooling\)' "$core_build"; then
  echo "Production :ekam-core dependencies must not include :ekam-tooling."
  exit 1
fi

# Legacy regression coverage is deliberately isolated to tests.
test_fixtures=(
  "ekam-core/src/test/kotlin/com/ekam/mvi/core/LegacyTestContracts.kt"
  "ekam-core/src/test/kotlin/com/ekam/mvi/core/LegacyEkamStore.kt"
  "ekam-core/src/test/kotlin/com/ekam/mvi/core/SimpleEkamStore.kt"
)
for fixture in "${test_fixtures[@]}"; do
  test -f "$fixture" || { echo "Missing legacy test fixture: $fixture"; exit 1; }
done

echo "Core/tooling dependency boundary and legacy source isolation verified."
