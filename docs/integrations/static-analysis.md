# Ekam static-analysis rules

Ekam ships two optional tooling artifacts:

- `ekam-detekt-rules`: a Detekt rule set for Kotlin source.
- `ekam-lint`: Android Lint checks for Kotlin/Java source.

Neither artifact is a runtime dependency of `:ekam-core`, `:ekam-platform`, or `:ekam-android`.

## Detekt

Add the custom rule artifact to the consuming build's Detekt plugin configuration:

```kotlin
dependencies {
  detektPlugins("com.ekam.mvi:ekam-detekt-rules:<ekam-version>")
}
```

Enable the Ekam rule set in `config/detekt/detekt.yml`:

```yaml
ekam:
  active: true
  EkamStateImmutability:
    active: true
```

`EkamStateImmutability` requires classes implementing `EkamState` to be data classes, rejects mutable `var` properties, and rejects mutable collection declarations such as `MutableList`, `MutableMap`, `MutableSet`, `ArrayList`, `HashMap`, and `HashSet`. Prefer read-only `List`, `Map`, and `Set` interfaces.

The repository also configures Detekt's forbidden-import rule for Firebase, LaunchDarkly, and Sentry SDK packages. Vendor imports belong in optional adapter modules, not core or feature modules.

## Android Lint

Add the custom lint artifact to Android modules:

```kotlin
dependencies {
  lintChecks("com.ekam.mvi:ekam-lint:<ekam-version>")
}
```

The `EkamStateImmutability` issue is an error and checks the same data-class, val-property, and read-only-collection invariants. The lint test suite includes a clean immutable-state fixture and a negative mutable-state fixture.

## Repository CI

CI runs the Detekt rule module tests, Android Lint positive/negative fixture tests, and the source-level vendor-import boundary guard. The rule modules are build-time tooling only and are not pulled into application runtime graphs.
