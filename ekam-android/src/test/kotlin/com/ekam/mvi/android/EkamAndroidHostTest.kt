package com.ekam.mvi.android

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.StatePersistence
import com.ekam.mvi.core.StateSaver
import com.ekam.mvi.core.StateStore
import com.ekam.mvi.core.createStateStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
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

@OptIn(ExperimentalCoroutinesApi::class)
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
  )

  private sealed interface DraftAction {
    data class SetQuery(val query: String) : DraftAction
    data object NextPage : DraftAction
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

  private class DraftStoreFactory(
    private val runtime: EkamRuntime,
    private val bootstrap: Boolean = false,
  ) {
    fun create(
      name: String,
      scope: CoroutineScope,
      persistence: StatePersistence<DraftState>? = null,
    ): StateStore<DraftState, DraftAction> = createStateStore(
      name = name,
      initialState = DraftState(),
      scope = scope,
      runtime = runtime,
      persistence = persistence,
    ) {
      if (bootstrap) {
        onStart {
          update { copy(query = "bootstrapped") }
        }
      }
      on<DraftAction.SetQuery> { action -> update { copy(query = action.query) } }
      on<DraftAction.NextPage> { update { copy(page = page + 1) } }
    }
  }

  private class ThinDraftViewModel(
    storeName: String,
    savedStateHandle: SavedStateHandle? = null,
    stateSaver: StateSaver<DraftState>? = null,
    dispatchers: EkamDispatchers,
    bootstrap: Boolean = false,
  ) : ViewModel() {
    private val runtime = EkamRuntime(
      dispatchers = dispatchers,
      clock = EkamClock { 1_700_000_000_000L },
    )
    private val store = DraftStoreFactory(runtime, bootstrap).create(
      name = storeName,
      scope = viewModelScope,
      persistence = if (savedStateHandle != null && stateSaver != null) {
        savedStateHandle.persist(stateSaver, dispatcher = runtime.dispatchers.main)
      } else {
        null
      },
    )

    val state: StateFlow<DraftState> = store.state

    fun onAction(action: DraftAction) {
      store.dispatch(action)
    }

    override fun onCleared() {
      store.close()
      super.onCleared()
    }

    fun triggerOnCleared() {
      onCleared()
    }
  }

  @Before
  fun setUp() {
    Dispatchers.setMain(mainDispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `SavedStateHandleBridge isolates prefixed keys, restores drafts, and falls back when empty`() {
    val handle = SavedStateHandle(mapOf("nav_arg_id" to "bean_42"))
    val fallback = DraftState(query = "default", page = 1, isLoading = true)

    assertEquals(fallback, SavedStateHandleBridge.restore(handle, DraftStateSaver, fallback))

    SavedStateHandleBridge.save(handle, DraftStateSaver, DraftState(query = "ethiopia", page = 3, isLoading = true))
    assertEquals("bean_42", handle.get<String>("nav_arg_id"))
    assertEquals("ethiopia", handle.get<String>("ekam_query"))
    assertEquals(3, handle.get<Int>("ekam_page"))

    val restored = SavedStateHandleBridge.restore(handle, DraftStateSaver, fallback)
    assertEquals(DraftState(query = "ethiopia", page = 3, isLoading = false), restored)

    SavedStateHandleBridge.save(handle, DraftStateSaver, DraftState(query = "custom", page = 9), prefix = "sub_")
    val customRestored = SavedStateHandleBridge.restore(handle, DraftStateSaver, fallback, prefix = "sub_")
    assertEquals("custom", customRestored.query)
    assertEquals(9, customRestored.page)
  }

  @Test
  fun `thin ViewModel restores from SavedStateHandle, persists transitions, and cleans up in onCleared`() = runTest(mainDispatcher) {
    val handle = SavedStateHandle(
      mapOf(
        "ekam_query" to "restored_query",
        "ekam_page" to 4,
      ),
    )
    val vm = ThinDraftViewModel(
      storeName = "DraftVmStore",
      savedStateHandle = handle,
      stateSaver = DraftStateSaver,
      dispatchers = TestDispatchers(mainDispatcher),
    )

    assertEquals("restored_query", vm.state.value.query)
    assertEquals(4, vm.state.value.page)

    vm.onAction(DraftAction.SetQuery("updated_roast"))
    vm.onAction(DraftAction.NextPage)
    runCurrent()
    advanceUntilIdle()

    assertEquals("updated_roast", vm.state.value.query)
    assertEquals(5, vm.state.value.page)
    assertEquals("updated_roast", handle.get<String>("ekam_query"))
    assertEquals(5, handle.get<Int>("ekam_page"))

    vm.triggerOnCleared()
  }

  @Test
  fun `thin ViewModel works without SavedStateHandle and executes onStart bootstrap`() = runTest(mainDispatcher) {
    val vm = ThinDraftViewModel(
      storeName = "BootstrapVmStore",
      savedStateHandle = null,
      stateSaver = null,
      dispatchers = TestDispatchers(mainDispatcher),
      bootstrap = true,
    )

    runCurrent()
    advanceUntilIdle()

    assertEquals("bootstrapped", vm.state.value.query)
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
