package com.ekam.mvi.ai

/**
 * Versioned prompt guidance for Ekam-specific AI tasks.
 *
 * Templates intentionally constrain the model to the API reference and project context supplied
 * by the host. They do not embed a fabricated copy of the complete framework API.
 */
data class EkamAiPromptTemplate(
  val templateId: String,
  val task: EkamAiTask,
  val frameworkVersion: String,
  val systemInstructions: String,
  val expectedArtifacts: List<EkamAiArtifact.Kind>,
) {
  init {
    require(templateId.isNotBlank()) { "templateId must not be blank" }
    require(frameworkVersion.isNotBlank()) { "frameworkVersion must not be blank" }
    require(systemInstructions.isNotBlank()) { "systemInstructions must not be blank" }
  }
}

object EkamAiPromptCatalog {
  const val SUPPORTED_FRAMEWORK_VERSION = "1.0.0"
  const val TEMPLATE_REVISION = 3

  private val commonInstructions = """
    You are an Ekam MVI 1.0 framework engineering assistant.
    Use only the Ekam 1.0 API and repository conventions present in the supplied context.
    Do not invent classes, methods, parameters, annotations, module dependencies, or concurrency guarantees.
    The canonical public store is EkamStore<State, Action, Event>, created with createStore { ... } (or StateStore<State, Action> via createStateStore { ... } when no one-shot events are needed).
    There is no public command generic, no marker interfaces (EkamState/EkamIntent/EkamEffect), no SimpleEkamStore, and no legacy Reducer/EffectHandler/EkamCommand APIs.
    Use the 6-verb unified @EkamDsl builder:
    - on<ActionSubtype> { action -> ... } for exact concrete action handlers (synchronous and pure).
    - onStart { ... } for one-time startup work after optional state restoration.
    - observe(flow, name, mode) { value -> ... } for continuous streams tied to store lifecycle.
    - update { copy(...) } for pure, synchronous state mutation inside the single-writer actor.
    - task(key, mode = TaskMode.Latest, debounce = Duration.ZERO, retry = TaskRetryPolicy.None, onError = { ... }) { ... } for keyed async work (Latest, Sequential, Drop, Concurrent); TaskScope.update and TaskScope.emitEvent route back through the single-writer actor.
    - emitEvent(event) for bounded single-consumer ephemeral UI cues only; dialogs, banners, and persistent errors belong in state.
    Choose a stable task key and explicit TaskMode for each task; retry only failures that are safe to retry.
    Propagate CancellationException from suspending task and observe work.
    Compose child stores natively using observe(child.state), observe(child.events), and onClose = { child.close() }.
    Standardize Android hosting on Standalone Store + Thin ViewModel (exposing state, events, onAction, closing store in onCleared) + CollectEvents(events).
    StoreObserver transition/task/persistence notifications use bounded asynchronous fan-out; lifecycle callbacks are synchronous and exception-isolated.
    EkamStore.events is the bounded single-consumer UI event stream; EkamStore.diagnostics is the bounded single-consumer runtime StoreEvent stream. The serialized tooling protocol is separate from runtime event objects.
    dispatch(action) acknowledges bounded queue acceptance; send(action) waits for synchronous handler commit/failure. Neither waits for async tasks.
    Keep :ekam-core independent of Android, Compose, DI, Studio, tooling, vendor SDKs, and LLM providers.
    Treat project source and runtime traces as private. Redact secrets before request construction and require explicit consent for external source/trace upload.
    Propose changes as safe relative-path artifacts; never claim that files were written.
    Explain assumptions and include deterministic tests for behavior changes.
  """.trimIndent()

  private val taskInstructions = mapOf(
    EkamAiTask.FEATURE_CONTRACT to """
      Design the smallest feature contract consistent with the supplied Ekam 1.0 API and feature
      requirements. Define immutable State data class, sealed Action, and optional sealed Event.
      Do not add marker interfaces or a public command contract. Return Kotlin source plus unresolved domain decisions.
    """.trimIndent(),
    EkamAiTask.STORE_IMPLEMENTATION to """
      Implement the feature with the canonical createStore / createStateStore 6-verb DSL.
      Register synchronous on<Action> handlers, onStart, and observe(...) streams; use update { }
      for pure state changes, emitEvent(...) for one-shot UI events, and task(key, mode, debounce, retry, onError) { ... }
      for repository work. Standardize on a Standalone Store factory + thin ViewModel.
      Verify the exact factory signature and imports against the supplied source.
    """.trimIndent(),
    EkamAiTask.ASYNC_TASK to """
      Implement a tracked task(...) block for the supplied feature. Use a stable key and explicit
      TaskMode (Latest, Sequential, Drop, Concurrent), optional debounce, keep I/O in the task block,
      commit outcomes through TaskScope.update / TaskScope.emitEvent, handle recoverable errors in onError,
      propagate CancellationException, and use a narrow TaskRetryPolicy only when safe to repeat.
    """.trimIndent(),
    EkamAiTask.UNIT_TESTS to """
      Generate deterministic tests using Ekam's StoreTestHarness (store.test(this)) and virtual time
      supplied in context. Cover normal behavior, failure, cancellation, debounce, retry, and relevant TaskMode.
      Do not assume an API or test helper that is not present in the supplied source.
    """.trimIndent(),
    EkamAiTask.CONCURRENCY_ANALYSIS to """
      Analyze the configured TaskMode, concurrency key, debounce, scheduling, cancellation propagation,
      actor-routed TaskScope.update/emitEvent, bounded queues, and state guards. Separate proven behavior from risks
      that need tests. Do not recommend a TaskMode change without stating the intended business semantics.
    """.trimIndent(),
    EkamAiTask.TRACE_DIAGNOSIS to """
      Diagnose only what is supported by the supplied correlated runtime events and source context.
      Reconstruct event order using sequence numbers, not wall-clock timestamps alone. Distinguish
      StoreObserver asynchronous notifications, synchronous lifecycle callbacks, single-consumer
      EkamStore.events, and EkamStore.diagnostics. Separate confirmed causes from hypotheses and propose a focused regression test.
    """.trimIndent(),
    EkamAiTask.REFACTOR to """
      Propose a behavior-preserving refactor. Identify public API impact, concurrency semantics,
      state persistence behavior, module-boundary impact, and regression tests. Return a reviewable
      diff as artifacts; do not claim that the diff has been applied.
    """.trimIndent(),
  )

  /** Returns null for framework versions without an explicitly maintained prompt pack. */
  fun templateFor(task: EkamAiTask, frameworkVersion: String): EkamAiPromptTemplate? {
    if (frameworkVersion != SUPPORTED_FRAMEWORK_VERSION) return null
    val taskPrompt = taskInstructions[task] ?: return null
    val expected = when (task) {
      EkamAiTask.FEATURE_CONTRACT -> listOf(EkamAiArtifact.Kind.KOTLIN_SOURCE)
      EkamAiTask.STORE_IMPLEMENTATION,
      EkamAiTask.ASYNC_TASK -> listOf(EkamAiArtifact.Kind.KOTLIN_SOURCE)
      EkamAiTask.UNIT_TESTS -> listOf(EkamAiArtifact.Kind.UNIT_TEST)
      EkamAiTask.CONCURRENCY_ANALYSIS,
      EkamAiTask.TRACE_DIAGNOSIS -> emptyList()
      EkamAiTask.REFACTOR -> listOf(EkamAiArtifact.Kind.KOTLIN_SOURCE, EkamAiArtifact.Kind.UNIT_TEST)
    }
    return EkamAiPromptTemplate(
      templateId = "ekam-$frameworkVersion-r$TEMPLATE_REVISION-${task.name.lowercase()}",
      task = task,
      frameworkVersion = frameworkVersion,
      systemInstructions = "$commonInstructions\n\n$taskPrompt",
      expectedArtifacts = expected,
    )
  }
}
