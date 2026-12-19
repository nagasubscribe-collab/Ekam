package com.example.ekamweather.presentation

import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamErrorException
import com.ekam.mvi.platform.EkamWorkState
import com.ekam.mvi.testing.FakeEkamPlatform
import com.ekam.mvi.testing.TestEkamDispatchers
import com.ekam.mvi.testing.test
import com.example.ekamweather.domain.DailyForecast
import com.example.ekamweather.domain.PresetCities
import com.example.ekamweather.domain.TemperatureUnit
import com.example.ekamweather.domain.WeatherCity
import com.example.ekamweather.domain.WeatherReport
import com.example.ekamweather.domain.WeatherRepository
import com.example.ekamweather.domain.formatTemperature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WeatherStoreTest {

  private val seattle = WeatherCity("Seattle", "Washington, United States", 47.6062, -122.3321)
  private val tokyo = WeatherCity("Tokyo", "Japan", 35.6762, 139.6503)

  private fun testWeatherPorts(dispatchers: TestEkamDispatchers): WeatherPlatformPorts =
    FakeEkamPlatform.create(
      dispatchers = dispatchers,
      initialFlags = mapOf(
        WeatherFlags.AiBriefing.key to true,
        WeatherFlags.FiveDayForecast.key to true,
      ),
    ).toWeatherPorts()

  private fun sampleReport(city: WeatherCity, tempC: Double = 18.5): WeatherReport = WeatherReport(
    city = city,
    observedAtIso = "2026-12-18T18:00",
    temperatureC = tempC,
    feelsLikeC = tempC - 1.0,
    humidityPercent = 72,
    windSpeedKmh = 11.4,
    weatherCode = 2,
    dailyForecast = listOf(
      DailyForecast("2026-12-18", 2, tempC + 2.0, tempC - 4.0),
      DailyForecast("2026-12-19", 61, tempC + 1.0, tempC - 5.0),
    ),
  )

  @Test
  fun `load search select city and toggle unit update state and persist to keyValueStore`() = runTest {
    val repository = object : WeatherRepository {
      override suspend fun searchCities(query: String): List<WeatherCity> =
        if (query.equals("sea", ignoreCase = true)) listOf(seattle) else emptyList()

      override suspend fun fetchWeather(city: WeatherCity): WeatherReport =
        sampleReport(city = city, tempC = if (city.name == "Seattle") 9.0 else 16.0)
    }
    val dispatcher = StandardTestDispatcher(testScheduler)
    val ports = testWeatherPorts(TestEkamDispatchers(dispatcher))
    val store = createWeatherStore(
      parentScope = this,
      repository = repository,
      ports = ports,
      searchDebounceMs = 0L,
    )

    store.test(this) {
      send(WeatherIntent.LoadCurrent)
      advanceUntilIdle()
      assertState { !it.isLoading && it.report?.city == PresetCities.first() && it.errorMessage == null }

      send(WeatherIntent.SearchQueryChanged("sea"))
      advanceUntilIdle()
      assertState { !it.isSearching && it.searchResults == listOf(seattle) }

      send(WeatherIntent.SelectCity(seattle))
      advanceUntilIdle()
      assertState {
        it.selectedCity == seattle &&
          it.searchQuery.isEmpty() &&
          it.searchResults.isEmpty() &&
          it.report?.temperatureC == 9.0 &&
          it.reviewStatusLabel != null
      }

      send(WeatherIntent.ToggleUnit)
      advanceUntilIdle()
      assertState { it.unit == TemperatureUnit.Fahrenheit }
      assertEquals("48°F", formatTemperature(9.0, TemperatureUnit.Fahrenheit))
      assertEquals("Fahrenheit", ports.keyValueStore.getString("weather_temperature_unit"))
      assertTrue(ports.analytics.recentEvents.value.any { it.name == "weather_city_selected" })
      assertTrue(ports.analytics.recentEvents.value.any { it.name == "weather_unit_toggled" })
      assertNoEffects()
    }
  }

  @Test
  fun `platform ports drive on-device AI tip, background sync, navigation, and connectivity auto-refresh`() = runTest {
    var fetchCount = 0
    val repository = object : WeatherRepository {
      override suspend fun searchCities(query: String): List<WeatherCity> = emptyList()

      override suspend fun fetchWeather(city: WeatherCity): WeatherReport {
        fetchCount++
        return sampleReport(city, tempC = 19.0)
      }
    }
    val dispatcher = StandardTestDispatcher(testScheduler)
    val ports = testWeatherPorts(TestEkamDispatchers(dispatcher))
    val store = createWeatherStore(
      parentScope = this,
      repository = repository,
      ports = ports,
      autoCheckUpdates = true,
    )
    // Attach a collector so WhileSubscribed EventSources (connectivity, flags, experiments, session) activate.
    val stateCollector = backgroundScope.launch(dispatcher) { store.state.collect() }

    store.test(this) {
      send(WeatherIntent.LoadCurrent)
      advanceUntilIdle()
      assertEquals(1, fetchCount)
      assertNotNull(currentState.updateAvailableVersion)

      // Port 15: On-Device AI
      send(WeatherIntent.GenerateAiTip)
      advanceUntilIdle()
      assertState { !it.isGeneratingAiTip && !it.aiTip.isNullOrBlank() && !it.aiTipEngine.isNullOrBlank() }

      // Port 14: WorkManager background sync
      send(WeatherIntent.ToggleBackgroundSync)
      advanceUntilIdle()
      assertState { it.backgroundSyncEnabled }
      assertEquals(EkamWorkState.Succeeded, ports.workScheduler.jobs.value.single().state)

      // Port 10: Connectivity EventSource offline -> online triggers auto-refresh
      send(WeatherIntent.ToggleSimulatedOffline)
      advanceUntilIdle()
      assertState { it.isOffline }
      send(WeatherIntent.ToggleSimulatedOffline)
      advanceUntilIdle()
      assertState { !it.isOffline }
      assertEquals(2, fetchCount)

      // Port 8 & 9 & 5: Feature flag, Experiment override, Session sign-in
      val initialVariant = currentState.heroVariant
      send(WeatherIntent.SetFeatureFlag(WeatherFlags.FiveDayForecast.key, false))
      send(WeatherIntent.CycleHeroVariant)
      send(WeatherIntent.ToggleSession)
      advanceUntilIdle()
      assertState {
        !it.fiveDayForecastEnabled &&
          it.heroVariant != initialVariant &&
          it.sessionDisplayName == "Maya Lin"
      }

      // Port 11: Navigation effect
      send(WeatherIntent.OpenDayDetail("2026-12-18"))
      assertEffects(
        WeatherEffect.ShowMessage("Background sync scheduled for San Francisco"),
        WeatherEffect.NavigateToDay("2026-12-18"),
      )
    }
    stateCollector.cancel()
  }

  @Test
  fun `short search query clear search and search failure are handled cleanly`() = runTest {
    var searchCalls = 0
    val repository = object : WeatherRepository {
      override suspend fun searchCities(query: String): List<WeatherCity> {
        searchCalls++
        throw IllegalStateException("Geocoding offline")
      }

      override suspend fun fetchWeather(city: WeatherCity): WeatherReport = sampleReport(city)
    }
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = createWeatherStore(
      parentScope = this,
      repository = repository,
      ports = testWeatherPorts(TestEkamDispatchers(dispatcher)),
      searchDebounceMs = 0L,
    )

    store.test(this) {
      send(WeatherIntent.SearchQueryChanged("s"))
      advanceUntilIdle()
      assertEquals(0, searchCalls)
      assertState { it.searchQuery == "s" && !it.isSearching && it.searchResults.isEmpty() }

      send(WeatherIntent.SearchQueryChanged("seattle"))
      advanceUntilIdle()
      assertEquals(1, searchCalls)
      assertState { !it.isSearching && it.searchResults.isEmpty() }
      assertEffects(WeatherEffect.ShowMessage("Geocoding offline"))

      send(WeatherIntent.ClearSearch)
      assertState { it.searchQuery.isEmpty() && it.searchResults.isEmpty() && !it.isSearching }
    }
  }

  @Test
  fun `recoverable fetch failure retries automatically and succeeds on second attempt`() = runTest {
    var attempts = 0
    val repository = object : WeatherRepository {
      override suspend fun searchCities(query: String): List<WeatherCity> = emptyList()

      override suspend fun fetchWeather(city: WeatherCity): WeatherReport {
        attempts++
        if (attempts == 1) {
          throw EkamErrorException(
            EkamError(code = "NETWORK_ERROR", message = "Temporary timeout", recoverable = true),
          )
        }
        return sampleReport(city, tempC = 21.0)
      }
    }
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = createWeatherStore(
      parentScope = this,
      repository = repository,
      ports = testWeatherPorts(TestEkamDispatchers(dispatcher)),
    )

    store.test(this) {
      send(WeatherIntent.LoadCurrent)
      advanceUntilIdle()
      assertEquals(2, attempts)
      assertState { !it.isLoading && it.report?.temperatureC == 21.0 && it.errorMessage == null }
      assertNoEffects()
    }
  }

  @Test
  fun `non-recoverable failure records crash report and refresh recovers`() = runTest {
    var shouldFail = true
    val repository = object : WeatherRepository {
      override suspend fun searchCities(query: String): List<WeatherCity> = emptyList()

      override suspend fun fetchWeather(city: WeatherCity): WeatherReport {
        if (shouldFail) {
          throw EkamErrorException(
            EkamError(code = "HTTP_400", message = "Invalid coordinates", recoverable = false),
          )
        }
        return sampleReport(city, tempC = 23.0)
      }
    }
    val dispatcher = StandardTestDispatcher(testScheduler)
    val ports = testWeatherPorts(TestEkamDispatchers(dispatcher))
    val store = createWeatherStore(
      parentScope = this,
      repository = repository,
      ports = ports,
    )

    store.test(this) {
      send(WeatherIntent.LoadCurrent)
      advanceUntilIdle()
      assertState { !it.isLoading && it.errorMessage == "Invalid coordinates" }
      assertTrue(ports.crashReporter.recentCrashes.value.isNotEmpty())
      assertEffects(WeatherEffect.ShowMessage("Invalid coordinates"))

      shouldFail = false
      send(WeatherIntent.Refresh)
      advanceUntilIdle()
      assertState { !it.isLoading && it.errorMessage == null && it.report?.temperatureC == 23.0 }
    }
  }

  @Test
  fun `selecting a new city cancels an in-flight weather request via ConcurrencyPolicy Latest`() = runTest {
    val firstStarted = CompletableDeferred<Unit>()
    val firstCancelled = CompletableDeferred<Unit>()
    val repository = object : WeatherRepository {
      override suspend fun searchCities(query: String): List<WeatherCity> = emptyList()

      override suspend fun fetchWeather(city: WeatherCity): WeatherReport {
        if (city.name == PresetCities.first().name) {
          firstStarted.complete(Unit)
          try {
            awaitCancellation()
          } finally {
            firstCancelled.complete(Unit)
          }
        }
        return sampleReport(city, tempC = 14.0)
      }
    }
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = createWeatherStore(
      parentScope = this,
      repository = repository,
      ports = testWeatherPorts(TestEkamDispatchers(dispatcher)),
    )

    store.test(this) {
      send(WeatherIntent.LoadCurrent)
      runCurrent()
      assertTrue(firstStarted.isCompleted)

      send(WeatherIntent.SelectCity(tokyo))
      advanceUntilIdle()
      assertTrue(firstCancelled.isCompleted)
      assertState { it.selectedCity == tokyo && it.report?.city == tokyo && !it.isLoading }
    }
  }

  @Test
  fun `closing the store cancels an in-flight weather request`() = runTest {
    val started = CompletableDeferred<Unit>()
    val cancelled = CompletableDeferred<Unit>()
    val repository = object : WeatherRepository {
      override suspend fun searchCities(query: String): List<WeatherCity> = emptyList()

      override suspend fun fetchWeather(city: WeatherCity): WeatherReport {
        started.complete(Unit)
        try {
          awaitCancellation()
        } finally {
          cancelled.complete(Unit)
        }
      }
    }
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = createWeatherStore(
      parentScope = this,
      repository = repository,
      ports = testWeatherPorts(TestEkamDispatchers(dispatcher)),
    )

    store.test(this) {
      send(WeatherIntent.LoadCurrent)
      runCurrent()
      assertTrue(started.isCompleted)

      store.close()
      runCurrent()
      assertTrue(cancelled.isCompleted)
      assertNoEffects()
    }
  }

  @Test
  fun `state saver persists and restores selected city and temperature unit`() {
    val original = WeatherState(selectedCity = seattle, unit = TemperatureUnit.Fahrenheit)
    val saved = WeatherStateSaver.save(original)
    val restored = WeatherStateSaver.restore(saved, fallback = WeatherState())

    assertEquals(seattle, restored.selectedCity)
    assertEquals(TemperatureUnit.Fahrenheit, restored.unit)
    assertNull(restored.report)
  }
}
