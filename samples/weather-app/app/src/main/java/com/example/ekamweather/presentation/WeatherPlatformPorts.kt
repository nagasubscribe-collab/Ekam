package com.example.ekamweather.presentation

import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.platform.BooleanFlag
import com.ekam.mvi.platform.EkamAnalytics
import com.ekam.mvi.platform.EkamAppReviewer
import com.ekam.mvi.platform.EkamAppUpdater
import com.ekam.mvi.platform.EkamConnectivity
import com.ekam.mvi.platform.EkamCrashReporter
import com.ekam.mvi.platform.EkamExperiment
import com.ekam.mvi.platform.EkamExperiments
import com.ekam.mvi.platform.EkamFeatureFlags
import com.ekam.mvi.platform.EkamKeyValueStore
import com.ekam.mvi.platform.EkamLogger
import com.ekam.mvi.platform.EkamOnDeviceAi
import com.ekam.mvi.platform.EkamPerformanceTracer
import com.ekam.mvi.platform.EkamPlatform
import com.ekam.mvi.platform.EkamRoute
import com.ekam.mvi.platform.EkamSessionProvider
import com.ekam.mvi.platform.EkamWorkScheduler
import com.ekam.mvi.platform.toEkamRuntime

enum class WeatherHeroVariant {
  Detailed,
  Compact,
}

object WeatherFlags {
  val AiBriefing = BooleanFlag(
    key = "weather_ai_briefing",
    defaultValue = true,
    description = "Show on-device AI outfit & commute tip on the current weather card",
  )

  val FiveDayForecast = BooleanFlag(
    key = "weather_5day_forecast",
    defaultValue = true,
    description = "Show the 5-day daily forecast list",
  )
}

object WeatherExperiments {
  val HeroLayout = EkamExperiment(
    key = "weather_hero_layout",
    variants = WeatherHeroVariant.entries,
    defaultVariant = WeatherHeroVariant.Detailed,
    description = "A/B test comparing Detailed vs Compact current weather hero card",
  )
}

sealed interface WeatherRoute : EkamRoute {
  data object Home : WeatherRoute {
    override val route: String = "weather/home"
  }

  data class DayDetail(val dateIso: String) : WeatherRoute {
    override val route: String = "weather/day/$dateIso"
  }

  companion object {
    const val DAY_DETAIL_PATTERN: String = "weather/day/{dateIso}"
  }
}

/**
 * Pure Kotlin holder of the platform ports used by [WeatherStore] so unit tests can inject
 * in-memory/default ports without an Android [android.content.Context].
 */
data class WeatherPlatformPorts(
  val runtime: EkamRuntime,
  val analytics: EkamAnalytics,
  val crashReporter: EkamCrashReporter,
  val logger: EkamLogger,
  val performanceTracer: EkamPerformanceTracer,
  val keyValueStore: EkamKeyValueStore,
  val featureFlags: EkamFeatureFlags,
  val sessionProvider: EkamSessionProvider,
  val experiments: EkamExperiments,
  val connectivity: EkamConnectivity,
  val appUpdater: EkamAppUpdater,
  val appReviewer: EkamAppReviewer,
  val workScheduler: EkamWorkScheduler,
  val onDeviceAi: EkamOnDeviceAi,
)

fun EkamPlatform.toWeatherPorts(): WeatherPlatformPorts = WeatherPlatformPorts(
  runtime = toEkamRuntime(),
  analytics = analytics,
  crashReporter = crashReporter,
  logger = logger,
  performanceTracer = performanceTracer,
  keyValueStore = keyValueStore,
  featureFlags = featureFlags,
  sessionProvider = sessionProvider,
  experiments = experiments,
  connectivity = connectivity,
  appUpdater = appUpdater,
  appReviewer = appReviewer,
  workScheduler = workScheduler,
  onDeviceAi = onDeviceAi,
)
