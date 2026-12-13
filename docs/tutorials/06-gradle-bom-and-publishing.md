# Tutorial 6: Gradle Convention Plugins, BOM & Version Catalog

Ekam MVI 1.0 uses a Now-in-Android-style `build-logic` composite build paired with a publishable **BOM (`:ekam-bom`)** and **Gradle Version Catalog (`:ekam-catalog`)** so scaling to 50+ feature modules requires zero Gradle copy-pasting ([ADR-009](../adr/ADR-009.md)).

---

## 1. The 6 Included Convention Plugins (`build-logic`)

| Plugin ID | Use For | What It Configures Automatically |
| :--- | :--- | :--- |
| `ekam.kotlin.jvm` | Pure Kotlin modules (`:ekam-core`, domain modules) | Kotlin JVM toolchain, Coroutines, JUnit — enforces zero Android imports |
| `ekam.android.library` | Android library modules (`:ekam-platform`, `:ekam-android`) | AGP 9 Android library setup, `minSdk 24`, Kotlin options, test defaults |
| `ekam.android.compose` | Compose-enabled UI modules | Compose compiler plugin, Compose BOM, Material 3, UI tooling |
| `ekam.android.feature` | Feature modules (`:feature:*`) | Applies `ekam.android.library` + `ekam.android.compose` + wires `:ekam-core`, `:ekam-platform`, `:ekam-android`, and `:ekam-testing` |
| `ekam.android.application` | Thin `:app` host module | Android Application config + Compose + Robolectric unit test support |
| `ekam.maven.publish` | Publishable artifacts (`:ekam-core`, `:ekam-platform`, `:ekam-android`, `:ekam-testing`, `:ekam-bom`, `:ekam-catalog`) | Maven coordinates, POM metadata, `-sources.jar` + `-javadoc.jar`, conditional GPG signing, and GitHub Packages repository |

---

## 2. Adding a New Feature Module in 30 Seconds

1. Create `feature/notifications/build.gradle.kts`:

```kotlin
plugins {
  id("ekam.android.feature")
}

android {
  namespace = "com.myapp.feature.notifications"
}
```

2. Register it in `settings.gradle.kts`:

```kotlin
include(":feature:notifications")
```

3. Add your 3 canonical files (`NotificationsContract.kt`, `NotificationsStore.kt`, `NotificationsScreen.kt`) — you're ready to build and test!

---

## 3. Publishing to GitHub Packages & Maven Local

All 6 publishable Ekam modules (`:ekam-core`, `:ekam-platform`, `:ekam-android`, `:ekam-testing`, `:ekam-bom`, `:ekam-catalog`) apply `ekam.maven.publish`, which configures complete POM metadata, `-sources.jar` / `-javadoc.jar` artifacts, conditional GPG signing, and the `GitHubPackages` Maven repository.

### Automated Release via GitHub Actions

`.github/workflows/publish-github-packages.yml` runs the unit test suite across all modules and publishes all 6 artifacts to GitHub Packages whenever you:

- Push a version tag matching `v*` (e.g. `git tag v1.0.0 && git push origin v1.0.0` — automatically strips the leading `v` into `EKAM_PUBLISH_VERSION=1.0.0`)
- Publish a **GitHub Release**
- Trigger **Actions → Publish to GitHub Packages → Run workflow** manually (with an optional version override)

GitHub's built-in `GITHUB_TOKEN` (with `packages: write`) authenticates publishing automatically — no extra publish token is required.

### Publishing Locally via Gradle

```bash
# Publish locally to ~/.m2/repository
./gradlew \
  :ekam-core:publishToMavenLocal \
  :ekam-platform:publishToMavenLocal \
  :ekam-android:publishToMavenLocal \
  :ekam-testing:publishToMavenLocal \
  :ekam-bom:publishToMavenLocal \
  :ekam-catalog:publishToMavenLocal

# Or publish directly to GitHub Packages (requires GITHUB_ACTOR + GITHUB_TOKEN or GPR_USER + GPR_KEY)
./gradlew \
  :ekam-core:publishAllPublicationsToGitHubPackagesRepository \
  :ekam-platform:publishAllPublicationsToGitHubPackagesRepository \
  :ekam-android:publishAllPublicationsToGitHubPackagesRepository \
  :ekam-testing:publishAllPublicationsToGitHubPackagesRepository \
  :ekam-bom:publishAllPublicationsToGitHubPackagesRepository \
  :ekam-catalog:publishAllPublicationsToGitHubPackagesRepository
```

Optional environment variable / Gradle property overrides:
- `EKAM_PUBLISH_GROUP` — override default `com.ekam.mvi` group (e.g. `io.github.nagasubscribe-collab` when publishing to Maven Central later)
- `EKAM_PUBLISH_VERSION` — override default version from `gradle/libs.versions.toml`
- `EKAM_GITHUB_PACKAGES_URL` — override default `https://maven.pkg.github.com/nagasubscribe-collab/ekam`

---

## 4. Optional GPG Artifact Signing

The `ekam.maven.publish` convention plugin automatically signs every artifact (`.jar`, `.aar`, `.pom`, `.module`, `-sources.jar`, `-javadoc.jar`) with ASCII-armored PGP signatures (`.asc`) whenever `SIGNING_KEY` is provided. Local builds and unsigned CI builds skip signing cleanly when `SIGNING_KEY` is unset.

To enable signed releases in GitHub Actions (**Settings → Secrets and variables → Actions**):

1. Generate a GPG key pair locally:
   ```bash
   gpg --full-generate-key
   gpg --armor --export-secret-keys <KEY_ID>
   ```
2. Add these repository secrets:
   - `SIGNING_KEY` — the full ASCII-armored private key (`-----BEGIN PGP PRIVATE KEY BLOCK-----...`)
   - `SIGNING_PASSWORD` — the passphrase protecting the key
   - `SIGNING_KEY_ID` *(optional)* — the last 8 characters of the key fingerprint (required if using a subkey)

---

## 5. Consuming Ekam from GitHub Packages (`:ekam-bom` + `:ekam-catalog`)

GitHub Packages requires a GitHub Personal Access Token (classic) with `read:packages` scope to download Maven artifacts.

### `settings.gradle.kts`

```kotlin
dependencyResolutionManagement {
  repositories {
    google()
    mavenCentral()
    maven {
      name = "GitHubPackages"
      url = uri("https://maven.pkg.github.com/nagasubscribe-collab/ekam")
      credentials {
        username = providers.gradleProperty("gpr.user")
          .orElse(providers.environmentVariable("GITHUB_ACTOR")).orNull
        password = providers.gradleProperty("gpr.key")
          .orElse(providers.environmentVariable("GITHUB_TOKEN")).orNull
      }
    }
  }
  versionCatalogs {
    create("ekam") {
      from("com.ekam.mvi:ekam-catalog:1.0.0")
    }
  }
}
```

Then in any module's `build.gradle.kts`:

```kotlin
dependencies {
  implementation(platform(ekam.ekam.bom))
  implementation(ekam.ekam.core)
  implementation(ekam.ekam.platform)
  implementation(ekam.ekam.android)
  testImplementation(ekam.ekam.testing)
}
```

When Ekam 1.1.0 ships, teams bump **one single string** (`1.0.0` → `1.1.0`) in `settings.gradle.kts` and every library and plugin updates in lockstep.

---

## 6. R8 Full-Mode Optimizations

Ekam ships with R8 full-mode-ready consumer ProGuard rules so your release APKs shrink aggressively without reflection surprises:

- **Zero blanket `-keep` rules**: `:ekam-core` needs no keep rules at all, `:ekam-platform` keeps only `EkamSyncWorker`'s WorkManager constructor (plus `-dontwarn` for optional ML Kit GenAI classes), and `:ekam-android` keeps only `EkamViewModel` subclass constructors for `ViewModelProvider`.
- **Obfuscation-safe concurrency keys**: `EkamCommand.concurrencyKey` defaults to `this::class.java.name` rather than `simpleName`, preventing two obfuscated commands in different packages from colliding onto the same single-letter key.
- **Release-mode runtime strip**: Call `EkamRuntimeConfig.configure(isDebug = BuildConfig.DEBUG)` in `Application.onCreate()` so release builds disable time-travel history snapshots and debug inspector logging.

Next up: **[Tutorial 7: Dependency Injection (Hilt, Koin & Manual DI)](07-dependency-injection.md)**.
