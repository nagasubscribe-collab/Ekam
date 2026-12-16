# Hilt integration

The optional `:ekam-hilt` artifact keeps Hilt out of the core and platform dependency graph. Add it only to an Android application that already uses Hilt.

```kotlin
dependencies {
  implementation("com.ekam.mvi:ekam-hilt:<ekam-version>")
}
```

The module contributes an application-scoped `EkamPlatform` in Hilt's `SingletonComponent`. Applications can contribute an `EkamPlatformConfigurer` into Hilt's set multibinding to customize ports through the existing builder:

```kotlin
@Module
@InstallIn(SingletonComponent::class)
object AppEkamBindings {
  @Provides
  @IntoSet
  fun analyticsConfigurer(analytics: EkamAnalytics): EkamPlatformConfigurer =
    EkamPlatformConfigurer { builder -> builder.analytics = analytics }
}
```

Do not perform network or disk IO from a configurer. Configure ports synchronously; the platform's existing default implementations remain in use for ports not overridden.

This guide describes the initial integration proposed in PR #50. The PR currently provides a single configurer set and platform singleton; dedicated multibindings for observers and network interceptors are follow-up work, not yet available.
