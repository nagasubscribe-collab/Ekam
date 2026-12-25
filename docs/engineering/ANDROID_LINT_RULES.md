# Ekam Android Lint rules

Ekam's internal `:ekam-lint` module provides project-specific checks. The Android application/library convention plugins attach it with `lintChecks` when the current root build includes `:ekam-lint`; independent composite consumers without that project are not given a broken project dependency.

## Current rule

**EkamStoreCreatedInComposable** is an error when the public `com.ekam.mvi.core.createStore` or `com.ekam.mvi.core.createStateStore` factory is called inside a function annotated with `androidx.compose.runtime.Composable`.

Stores own actors, task jobs, and lifecycle resources. Creating them during recomposition can create duplicate instances and leaves cleanup ownership ambiguous. Construct stores in a Standalone Store factory hosted by a thin `ViewModel` (or another explicit lifecycle owner) and pass state/callbacks to composables.

The detector checks the resolved Ekam core factories, so unrelated functions with the same name are not reported. Its unit test includes composable and non-composable calls for both `createStore` and `createStateStore` to guard against false positives.

## Run

```bash
./gradlew :ekam-lint:test
./gradlew :app:lint :feature:roastops:lint :feature:lab:lint
```

The rule is applied to Android modules in the source build through the convention plugins and is embedded into the published `:ekam-android` AAR through `lintPublish`. Consumers of that AAR receive the rule without adding a separate lint dependency.
