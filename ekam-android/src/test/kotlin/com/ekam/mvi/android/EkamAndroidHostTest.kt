package com.ekam.mvi.android

import androidx.lifecycle.SavedStateHandle
import com.ekam.mvi.core.EffectHandler
import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamCommand
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamInspectorRegistry
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.NoEffect
import com.ekam.mvi.core.Reducer
import com.ekam.mvi.core.StateSaver
import com.ekam.mvi.core.noChange
import com.ekam.mvi.core.withCommand
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class, EkamExperimentalApi::class)
class EkamAndroidHostTest {

  private val mainDispatcher = StandardTestDispatcher()

  private class TestDispatchers(private val d: TestDispatcher) : EkamDispatchers {
    override val main: CoroutineDispatcher = d
    override val io: CoroutineDispatcher = d
    override val default: CoroutineDispatcher = d
  }

  private data class DraftState(
    val query: String = "",
    val page: Int = 1,
    val isLoading: Boolean = false,
  ) : EkamState

  private sealed interface DraftIntent : EkamIntent {
    data class SetQuery(val query: String) : DraftIntent
    data object NextPage : DraftIntent
    data object Bootstrapped : DraftIntent
  }

  private sealed interface DraftCommand : EkamCommand {
    data object RunBootstrap : DraftCommand
  }

  private object DraftStateSaver : StateSaver<DraftState> {
    override fun save(state: DraftState): Map<String, Any?> = mapOf(
      "query" to state.query,
      "page" to state.page,
    )

    override fun restore(saved: Map<String, Any?>, fallback: DraftState): DraftState =
      fallback.copy(
        query = saved["query"] as? String ?: fallback.query,
        page = saved["page"] as? Int ?: fallback.page,
        isLoading = false,
      )
  }

  private val draftReducer = Reducer<DraftState, DraftIntent, DraftCommand, NoEffect> { state, intent ->
    when (intent) {
      is DraftIntent.SetQuery -> state.copy(query = intent.query).noChange()
      DraftIntent.NextPage -> state.copy(page = state.page + 1).noChange()
      DraftIntent.Bootstrapped -> state.copy(query = "bootstrapped").noChange()
    }
  }

  private class TestDraftViewModel(
    storeName: String,
    savedStateHandle: SavedStateHandle? = null,
    stateSaver: StateSaver<DraftState>? = null,
    dispatchers: EkamDispatchers,
    bootstrapCommands: List<DraftCommand> = emptyList(),
  ) : EkamViewModel<DraftState, DraftIntent, DraftCommand, NoEffect>(
    storeName = storeName,
    defaultInitialState = DraftState(),
    reducer = Reducer { state, intent ->
      when (intent) {
        is DraftIntent.SetQuery -> state.copy(query = intent.query).noChange()
        DraftIntent.NextPage -> state.copy(page = state.page + 1).noChange()
        DraftIntent.Bootstrapped -> state.copy(query = "bootstrapped").noChange()
      }
    },
    effectHandler = object : EffectHandler<DraftCommand, DraftIntent> {
      override suspend fun handle(command: DraftCommand, emit: suspend (DraftIntent) -> Unit) {
        if (command == DraftCommand.RunBootstrap) emit(DraftIntent.Bootstrapped)
      }
    },
    savedStateHandle = savedStateHandle,
    stateSaver = stateSaver,
    dispatchers = dispatchers,
    clock = EkamClock { 1_700_000_000_000L },
    bootstrapCommands = bootstrapCommands,
    enableInspector = true,
  ) {
    fun triggerOnCleared() {
      onCleared()
    }
  }

  @Before
  fun setUp() {
    Dispatchers.setMain(mainDispatcher)
    EkamInspectorRegistry.clear()
  }

  @After
  fun tearDown() {
    EkamInspectorRegistry.clear()
    Dispatchers.resetMain()
  }

  @Test
  fun `SavedStateHandleBridge isolates prefixed keys, restores drafts, and falls back when empty`() {
    val handle = SavedStateHandle(mapOf("nav_arg_id" to "bean_42"))
    val fallback = DraftState(query = "default", page = 1, isLoading = true)

    // Empty ekam_ namespace returns fallback untouched
    assertEquals(fallback, SavedStateHandleBridge.restore(handle, DraftStateSaver, fallback))

    // Save writes prefixed keys without overwriting navigation arguments
    SavedStateHandleBridge.save(handle, DraftStateSaver, DraftState(query = "ethiopia", page = 3, isLoading = true))
    assertEquals("bean_42", handle.get<String>("nav_arg_id"))
    assertEquals("ethiopia", handle.get<String>("ekam_query"))
    assertEquals(3, handle.get<Int>("ekam_page"))

    // Restore reads only prefixed keys and resets transient isLoading
    val restored = SavedStateHandleBridge.restore(handle, DraftStateSaver, fallback)
    assertEquals(DraftState(query = "ethiopia", page = 3, isLoading = false), restored)

    // Custom prefix isolates independent sub-states in the same handle
    SavedStateHandleBridge.save(handle, DraftStateSaver, DraftState(query = "custom", page = 9), prefix = "sub_")
    val customRestored = SavedStateHandleBridge.restore(handle, DraftStateSaver, fallback, prefix = "sub_")
    assertEquals("custom", customRestored.query)
    assertEquals(9, customRestored.page)
  }

  @Test
  fun `EkamViewModel restores from SavedStateHandle, persists transitions, and cleans up in onCleared`() = runTest(mainDispatcher) {
    val handle = SavedStateHandle(
      mapOf(
        "ekam_query" to "restored_query",
        "ekam_page" to 4,
      ),
    )
    val vm = TestDraftViewModel(
      storeName = "DraftVmStore",
      savedStateHandle = handle,
      stateSaver = DraftStateSaver,
      dispatchers = TestDispatchers(mainDispatcher),
    )

    assertEquals("restored_query", vm.store.state.value.query)
    assertEquals(4, vm.store.state.value.page)
    assertTrue(EkamInspectorRegistry.stores.value.containsKey("DraftVmStore"))

    vm.dispatch(DraftIntent.SetQuery("updated_roast"))
    vm.dispatch(DraftIntent.NextPage)
    runCurrent()
    advanceUntilIdle()

    assertEquals("updated_roast", vm.store.state.value.query)
    assertEquals(5, vm.store.state.value.page)
    assertEquals("updated_roast", handle.get<String>("ekam_query"))
    assertEquals(5, handle.get<Int>("ekam_page"))

    vm.triggerOnCleared()
    assertFalse(EkamInspectorRegistry.stores.value.containsKey("DraftVmStore"))
  }

  @Test
  fun `EkamViewModel works without SavedStateHandle and runs bootstrapCommands`() = runTest(mainDispatcher) {
    val vm = TestDraftViewModel(
      storeName = "BootstrapVmStore",
      savedStateHandle = null,
      stateSaver = null,
      dispatchers = TestDispatchers(mainDispatcher),
      bootstrapCommands = listOf(DraftCommand.RunBootstrap),
    )

    runCurrent()
    advanceUntilIdle()

    assertEquals("bootstrapped", vm.store.state.value.query)
    vm.triggerOnCleared()
  }

  @Test
  fun `SavedStateHandleBridge removes stale prefixed keys while preserving navigation args`() {
    val handle = SavedStateHandle(mapOf("nav_arg_id" to "bean_99"))
    val sparseSaver = object : StateSaver<DraftState> {
      override fun save(state: DraftState): Map<String, Any?> = buildMap {
        if (state.query.isNotEmpty()) put("query", state.query)
        put("page", state.page)
      }

      override fun restore(saved: Map<String, Any?>, fallback: DraftState): DraftState =
        fallback.copy(
          query = saved["query"] as? String ?: "",
          page = saved["page"] as? Int ?: fallback.page,
        )
    }

    SavedStateHandleBridge.save(handle, sparseSaver, DraftState(query = "kenya", page = 2))
    assertTrue(handle.contains("ekam_query"))

    // Clearing query omits "query" from the saved map; stale ekam_query must be removed
    SavedStateHandleBridge.save(handle, sparseSaver, DraftState(query = "", page = 2))
    assertFalse(handle.contains("ekam_query"))
    assertEquals(2, handle.get<Int>("ekam_page"))
    assertEquals("bean_99", handle.get<String>("nav_arg_id"))
  }
  @Test
  fun `versioned state saver migrates legacy values and writes schema metadata`() {
    val handle = SavedStateHandle(mapOf("ekam_old_query" to "legacy"))
    val migratedSaver = object : StateSaver<DraftState> {
      override val schemaVersion = 2
      override fun migrate(fromVersion: Int, saved: Map<String, Any?>): Map<String, Any?>? =
        when (fromVersion) {
          1 -> mapOf("query" to saved["old_query"])
          2 -> saved
          else -> null
        }
      override fun save(state: DraftState): Map<String, Any?> = mapOf("query" to state.query)
      override fun restore(saved: Map<String, Any?>, fallback: DraftState): DraftState =
        fallback.copy(query = saved["query"] as? String ?: fallback.query)
    }

    val restored = SavedStateHandleBridge.restore(handle, migratedSaver, DraftState())
    assertEquals("legacy", restored.query)

    SavedStateHandleBridge.save(handle, migratedSaver, DraftState(query = "new"))
    assertEquals(2, handle.get<Int>("ekam___ekam_schema_version"))
    assertEquals("new", handle.get<String>("ekam_query"))
  }

  @Test
  fun `state saver safely falls back for future schemas and restore exceptions`() {
    val errors = mutableListOf<Throwable>()
    val handle = SavedStateHandle(
      mapOf("ekam_query" to "future", "ekam___ekam_schema_version" to 99),
    )
    val fallback = DraftState(query = "safe")
    val futureResult = SavedStateHandleBridge.restore(
      handle, DraftStateSaver, fallback, onRestoreError = errors::add,
    )
    assertEquals(fallback, futureResult)
    assertEquals(1, errors.size)

    val brokenSaver = object : StateSaver<DraftState> {
      override fun save(state: DraftState): Map<String, Any?> = emptyMap()
      override fun restore(saved: Map<String, Any?>, fallback: DraftState): DraftState =
        error("corrupt payload")
    }
    val restoreErrors = mutableListOf<Throwable>()
    val result = SavedStateHandleBridge.restore(
      SavedStateHandle(mapOf("ekam_query" to "broken")),
      brokenSaver,
      fallback,
      onRestoreError = restoreErrors::add,
    )
    assertEquals(fallback, result)
    assertEquals("corrupt payload", restoreErrors.single().message)
  }

  @Test
  fun `state saver rejects oversized and unsupported values before mutating handle`() {
    val handle = SavedStateHandle(mapOf("ekam_query" to "previous", "nav_id" to "kept"))
    val oversizedSaver = object : StateSaver<DraftState> {
      override fun save(state: DraftState): Map<String, Any?> = mapOf("query" to "x".repeat(128))
      override fun restore(saved: Map<String, Any?>, fallback: DraftState): DraftState = fallback
    }
    val oversized = runCatching {
      SavedStateHandleBridge.save(handle, oversizedSaver, DraftState(), maxBytes = 32)
    }.exceptionOrNull()
    assertTrue(oversized is IllegalArgumentException)
    assertEquals("previous", handle.get<String>("ekam_query"))
    assertEquals("kept", handle.get<String>("nav_id"))

    val unsupportedSaver = object : StateSaver<DraftState> {
      override fun save(state: DraftState): Map<String, Any?> = mapOf("query" to listOf("not", "bundle-safe"))
      override fun restore(saved: Map<String, Any?>, fallback: DraftState): DraftState = fallback
    }
    val unsupported = runCatching {
      SavedStateHandleBridge.save(handle, unsupportedSaver, DraftState())
    }.exceptionOrNull()
    assertTrue(unsupported is IllegalArgumentException)
    assertEquals("previous", handle.get<String>("ekam_query"))
  }

  @Test
  fun `state saver restores only selected durable fields and ignores transient flags`() {
    val handle = SavedStateHandle()
    SavedStateHandleBridge.save(handle, DraftStateSaver, DraftState(query = "persist", page = 8, isLoading = true))
    assertFalse(handle.contains("ekam_isLoading"))
    val restored = SavedStateHandleBridge.restore(handle, DraftStateSaver, DraftState(isLoading = true))
    assertEquals(DraftState(query = "persist", page = 8, isLoading = false), restored)
  }

}
