# Tutorial 8: Enforce Immutable State with Detekt and Android Lint

This tutorial adds compile-time feedback for two important Ekam conventions:

- Every class implementing `EkamState` is a Kotlin `data class`.
- State properties use `val` and read-only collection interfaces (`List`, `Set`, `Map`), not mutable properties or mutable collection implementations.

Ekam provides two complementary tools: a custom Detekt rule for Kotlin source and a custom Android Lint check for Android modules. Both are build-time tooling; neither belongs on an application's runtime classpath.

> **Version note:** The custom artifacts are introduced by the open Ekam 1.2 implementation PRs. Use the same version as the rest of your Ekam artifacts after that release is published. Until then, include the modules from the repository or publish them to a private Maven repository for local validation.

## 1. Add the Detekt plugin and Ekam rule set

Apply the Detekt Gradle plugin in the root build (or your convention plugin). Keep the plugin version centralized in the version catalog:

```toml
[versions]
detekt = "2.0.0-alpha.7"

[plugins]
detekt = { id = "dev.detekt", version.ref = "detekt" }
```

Apply it to the Kotlin modules that should be checked:

```kotlin
plugins {
  alias(libs.plugins.detekt)
}

dependencies {
  detektPlugins("com.ekam.mvi:ekam-detekt-rules:<ekam-version>")
}
```

If your project uses a shared convention plugin, apply Detekt and add the rule artifact there instead of repeating the configuration in every module.

## 2. Enable the Ekam immutability rule

Add the custom rule set to your Detekt configuration:

```yaml
ekam:
  active: true
  EkamStateImmutability:
    active: true
```

The rule reports state implementations that are not data classes, mutable `var` properties, and mutable collection declarations such as `MutableList`, `MutableSet`, `MutableMap`, `ArrayList`, `HashMap`, or `HashSet`.

A compliant state looks like this:

```kotlin
data class CartState(
  val items: List<CartItem> = emptyList(),
  val selectedIds: Set<String> = emptySet(),
  val quantities: Map<String, Int> = emptyMap(),
) : EkamState
```

Avoid exposing mutable collections even through a `val`: the reference may be stable while the collection itself can still change.

## 3. Add the Android Lint checks

For Android application or library modules, add the custom lint artifact:

```kotlin
dependencies {
  lintChecks("com.ekam.mvi:ekam-lint:<ekam-version>")
}
```

The custom `EkamStateImmutability` issue checks the same state contract and is configured as an error. It is useful when a team wants Android Lint to enforce the rule as part of the standard Android build.

The Ekam repository attaches the custom lint artifact to its Android modules and tests the detector with both a valid immutable-state fixture and an invalid mutable-state fixture.

## 4. Run the checks locally

From the Ekam repository root:

```bash
# Run the custom rule unit tests
./gradlew :ekam-detekt-rules:test :ekam-lint:test

# Run the configured Detekt tasks
./gradlew detektAll

# Run Android Lint across Android modules
./gradlew lint
```

A normal pull request also runs these tasks in CI. Fix the reported source rather than suppressing the rule globally. If a state truly needs a mutable working buffer, keep it inside the effect handler or another non-state implementation detail and publish immutable snapshots to the store.

## 5. Keep vendor SDKs outside feature and core modules

The repository combines the state rule with architecture-boundary enforcement. Firebase, LaunchDarkly, and Sentry imports are restricted from framework and feature source sets; vendor-specific implementations belong in optional adapter modules behind `EkamPlatform` ports.

The source-level boundary check is dependency-free, while Detekt's forbidden-import configuration provides Kotlin-level feedback. Run the architecture guard with:

```bash
python3 scripts/test_architecture_boundaries.py
python3 scripts/verify_architecture_boundaries.py
```

The intended dependency direction is:

```text
Feature modules  -> Ekam core / platform / Android APIs
Optional adapters -> Vendor SDKs + Ekam platform ports
Detekt / Lint     -> Build-time tooling only
```

## 6. What belongs in consumer builds?

| Tool | Add to | Runtime dependency? |
| :--- | :--- | :--- |
| Detekt Gradle plugin | Root or Kotlin convention plugin | No |
| `ekam-detekt-rules` | Detekt plugin configuration via `detektPlugins` | No |
| `ekam-lint` | Android modules via `lintChecks` | No |
| Vendor import guard | Repository CI / source verification | No |

See the [static-analysis integration reference](../integrations/static-analysis.md) for the artifact coordinates, rule behavior, and CI implementation. Continue with [Tutorial 7: Dependency Injection](07-dependency-injection.md) if you need to wire `EkamPlatform` into an application.
