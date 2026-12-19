package com.example.ekamweather.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamErrorException
import com.ekam.mvi.testing.EkamComposeRobot
import com.ekam.mvi.testing.given
import com.ekam.mvi.testing.thenVerify
import com.ekam.mvi.testing.whenUser
import com.example.ekamweather.domain.DailyForecast
import com.example.ekamweather.domain.WeatherCity
import com.example.ekamweather.domain.WeatherReport
import com.example.ekamweather.domain.WeatherRepository
import com.example.ekamweather.presentation.WeatherIntent
import com.example.ekamweather.presentation.createWeatherStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Layer 2 BDD Robot for [WeatherScreen] built on `:ekam-testing`'s [EkamComposeRobot]. */
private class WeatherScreenRobot(rule: ComposeTestRule) : EkamComposeRobot(rule) {
  fun waitForText(text: String) {
    rule.waitUntil(timeoutMillis = 5_000L) {
      runCatching {
        assertTextVisible(text)
        true
      }.getOrDefault(false)
    }
  }

  fun toggleTemperatureUnit() {
    tapTag("weather_unit_toggle")
  }

  fun searchCity(query: String) {
    typeIntoTag("weather_search_input", query)
  }

  fun selectSearchResult(cityName: String) {
    waitForText(cityName)
    tapTag("weather_search_result_$cityName")
  }

  fun tapRetry() {
    tapTag("weather_retry_button")
  }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WeatherScreenRobotTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  private val seattle = WeatherCity("Seattle", "Washington, United States", 47.6062, -122.3321)

  @After
  fun tearDown() {
    scope.cancel()
  }

  private fun reportFor(city: WeatherCity, tempC: Double): WeatherReport = WeatherReport(
    city = city,
    observedAtIso = "2026-12-18T18:00",
    temperatureC = tempC,
    feelsLikeC = tempC - 1.0,
    humidityPercent = 70,
    windSpeedKmh = 10.0,
    weatherCode = 0,
    dailyForecast = listOf(
      DailyForecast("2026-12-18", 0, tempC + 2.0, tempC - 3.0),
      DailyForecast("2026-12-19", 61, tempC + 1.0, tempC - 4.0),
    ),
  )

  @Test
  fun userSeesWeatherTogglesUnitAndSearchesCity() {
    val repository = object : WeatherRepository {
      override suspend fun searchCities(query: String): List<WeatherCity> =
        if (query.contains("sea", ignoreCase = true)) listOf(seattle) else emptyList()

      override suspend fun fetchWeather(city: WeatherCity): WeatherReport =
        reportFor(city, tempC = if (city.name == "Seattle") 10.0 else 20.0)
    }
    val store = createWeatherStore(
      parentScope = scope,
      repository = repository,
      searchDebounceMs = 0L,
    )
    composeRule.setContent {
      MaterialTheme {
        WeatherScreen(store = store)
      }
    }
    store.dispatch(WeatherIntent.LoadCurrent)

    WeatherScreenRobot(composeRule)
      .given("initial weather loads for San Francisco") {
        waitForText("20°C")
        assertTagVisible("weather_current_card")
        assertTextVisible("Clear sky")
        assertTextVisible("5-Day Forecast")
      }
      .whenUser("toggles temperature unit to Fahrenheit") {
        toggleTemperatureUnit()
      }
      .thenVerify("temperature displays in Fahrenheit") {
        assertTextVisible("68°F")
      }
      .whenUser("searches for Seattle and selects it") {
        searchCity("sea")
        selectSearchResult("Seattle")
      }
      .thenVerify("Seattle weather loads in Fahrenheit") {
        waitForText("50°F")
        assertTextVisible("Seattle, Washington, United States")
      }
  }

  @Test
  fun userRecoversFromErrorUsingRetryButton() {
    var shouldFail = true
    val repository = object : WeatherRepository {
      override suspend fun searchCities(query: String): List<WeatherCity> = emptyList()

      override suspend fun fetchWeather(city: WeatherCity): WeatherReport {
        if (shouldFail) {
          throw EkamErrorException(
            EkamError(code = "HTTP_400", message = "Forecast unavailable", recoverable = false),
          )
        }
        return reportFor(city, tempC = 15.0)
      }
    }
    val store = createWeatherStore(parentScope = scope, repository = repository)
    composeRule.setContent {
      MaterialTheme {
        WeatherScreen(store = store)
      }
    }
    store.dispatch(WeatherIntent.LoadCurrent)

    WeatherScreenRobot(composeRule)
      .given("initial load fails and shows the error card") {
        waitForText("Forecast unavailable")
        assertTagVisible("weather_error_card")
      }
      .whenUser("network recovers and user taps Retry") {
        shouldFail = false
        tapRetry()
      }
      .thenVerify("current weather card loads") {
        waitForText("15°C")
        assertTagVisible("weather_current_card")
      }
  }
}
