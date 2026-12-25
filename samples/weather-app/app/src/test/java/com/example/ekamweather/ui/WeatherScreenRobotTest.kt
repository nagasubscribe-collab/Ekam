package com.example.ekamweather.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import com.ekam.mvi.android.collectState
import com.ekam.mvi.core.DefaultEkamDispatchers
import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamErrorException
import com.ekam.mvi.testing.EkamComposeRobot
import com.ekam.mvi.testing.FakeEkamPlatform
import com.ekam.mvi.testing.RecordingNavigator
import com.ekam.mvi.testing.given
import com.ekam.mvi.testing.thenVerify
import com.ekam.mvi.testing.whenUser
import com.example.ekamweather.domain.DailyForecast
import com.example.ekamweather.domain.WeatherCity
import com.example.ekamweather.domain.WeatherReport
import com.example.ekamweather.domain.WeatherRepository
import com.example.ekamweather.presentation.WeatherAction
import com.example.ekamweather.presentation.WeatherFlags
import com.example.ekamweather.presentation.WeatherPlatformPorts
import com.example.ekamweather.presentation.WeatherRoute
import com.example.ekamweather.presentation.WeatherStore
import com.example.ekamweather.presentation.toWeatherPorts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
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

  fun waitForTag(tag: String) {
    rule.waitUntil(timeoutMillis = 5_000L) {
      runCatching {
        assertTagVisible(tag)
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

  fun requestAiTip() {
    tapTag("weather_ai_tip_button")
  }

  fun openDayDetail(dateIso: String) {
    rule.onNodeWithTag("weather_list", useUnmergedTree = true)
      .performScrollToNode(hasTestTag("weather_day_row_$dateIso"))
    tapTag("weather_day_row_$dateIso")
  }

  fun openPortsDialog() {
    tapTag("weather_ports_button")
    waitForTag("weather_ports_dialog")
  }

  fun toggleSimulatedOfflineInDialog() {
    tapTag("port_toggle_offline")
    tapTag("weather_ports_close")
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

  private fun testWeatherPorts(): WeatherPlatformPorts =
    FakeEkamPlatform.create(
      dispatchers = DefaultEkamDispatchers,
      initialFlags = mapOf(
        WeatherFlags.AiBriefing.key to true,
        WeatherFlags.FiveDayForecast.key to true,
      ),
    ).toWeatherPorts()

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
  fun userSeesWeatherTogglesUnitSearchesCityRequestsAiTipAndNavigatesToDayDetail() {
    val navigator = RecordingNavigator()
    val repository = object : WeatherRepository {
      override suspend fun searchCities(query: String): List<WeatherCity> =
        if (query.contains("sea", ignoreCase = true)) listOf(seattle) else emptyList()

      override suspend fun fetchWeather(city: WeatherCity): WeatherReport =
        reportFor(city, tempC = if (city.name == "Seattle") 10.0 else 20.0)
    }
    val ports = testWeatherPorts()
    val store = WeatherStore(repository = repository, ports = ports).create(
      scope = scope,
      searchDebounceMs = 0L,
    )
    composeRule.setContent {
      MaterialTheme {
        val state by store.collectState()
        WeatherScreen(
          state = state,
          events = store.events,
          onAction = store::dispatch,
          ports = ports,
          navigator = navigator,
        )
      }
    }
    store.dispatch(WeatherAction.LoadCurrent)

    WeatherScreenRobot(composeRule)
      .given("initial weather loads for San Francisco") {
        waitForText("20°C")
        assertTagVisible("weather_current_card")
        assertTextVisible("Clear sky")
        assertTextVisible("5-Day Forecast")
      }
      .whenUser("toggles temperature unit to Fahrenheit and requests on-device AI tip") {
        toggleTemperatureUnit()
        requestAiTip()
      }
      .thenVerify("temperature displays in Fahrenheit and AI tip renders") {
        assertTextVisible("68°F")
        waitForTag("weather_ai_tip_text")
      }
      .whenUser("searches for Seattle, selects it, and opens day detail") {
        searchCity("sea")
        selectSearchResult("Seattle")
        waitForText("50°F")
        openDayDetail("2026-12-18")
      }
      .thenVerify("navigator received DayDetail route for 2026-12-18") {
        assertEquals(listOf(WeatherRoute.DayDetail("2026-12-18").route), navigator.navigatedRoutes)
      }
  }

  @Test
  fun userSimulatesOfflineModeViaPlatformPortsDialog() {
    val repository = object : WeatherRepository {
      override suspend fun searchCities(query: String): List<WeatherCity> = emptyList()
      override suspend fun fetchWeather(city: WeatherCity): WeatherReport = reportFor(city, tempC = 18.0)
    }
    val ports = testWeatherPorts()
    val store = WeatherStore(repository = repository, ports = ports).create(scope = scope)
    composeRule.setContent {
      MaterialTheme {
        val state by store.collectState()
        WeatherScreen(
          state = state,
          events = store.events,
          onAction = store::dispatch,
          ports = ports,
        )
      }
    }
    store.dispatch(WeatherAction.LoadCurrent)

    WeatherScreenRobot(composeRule)
      .given("initial weather is displayed") {
        waitForText("18°C")
      }
      .whenUser("opens Platform Ports dialog and toggles Simulate Offline") {
        openPortsDialog()
        toggleSimulatedOfflineInDialog()
      }
      .thenVerify("offline banner is shown on the main screen") {
        waitForTag("weather_offline_banner")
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
    val ports = testWeatherPorts()
    val store = WeatherStore(repository = repository, ports = ports).create(scope = scope)
    composeRule.setContent {
      MaterialTheme {
        val state by store.collectState()
        WeatherScreen(
          state = state,
          events = store.events,
          onAction = store::dispatch,
          ports = ports,
        )
      }
    }
    store.dispatch(WeatherAction.LoadCurrent)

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
