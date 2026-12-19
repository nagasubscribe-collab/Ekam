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
  const val TEMPLATE_REVISION = 2

  private val commonInstructions = """
    You are an Ekam MVI 1.0 framework engineering assistant.
    Use only the Ekam 1.0 API and repository conventions present in the supplied context.
    Do not invent classes, methods, parameters, annotations, module dependencies, or concurrency guarantees.
    The canonical public store is EkamStore<State, Intent, Effect>, created with ekamStore { on<Intent> { ... } }.
    There is no public command generic. Do not generate legacy Reducer, EffectHandler, EkamCommand, or four-generic store APIs.
    Keep on<Intent> handlers synchronous and pure. Compose state changes into one logical reduce { ... } transition.
    Use effect(...) for one-shot UI actions, not durable Boolean state flags.
    Put I/O and suspension in tracked runAsync(key, policy, retryPolicy, onFailure) { ... } tasks and return typed result intents with send(...).
    Choose a stable task key and explicit ConcurrencyPolicy for each task; retry only failures that are safe to retry.
    Propagate cancellation from suspending task and event-source work.
    StoreObserver transition/task/persistence notifications use bounded asynchronous fan-out; lifecycle callbacks are synchronous and exception-isolated.
    EkamStore.events is a bounded single-consumer stream, not broadcast. The serialized tooling protocol is separate from runtime event objects.
    dispatch(intent) acknowledges bounded queue acceptance; send(intent) waits for synchronous transition commit/failure. Neither waits for effects or async tasks.
    Treat state as immutable and child ownership as explicit.
    Keep core independent of Android, Compose, DI, Studio, tooling, vendor SDKs, and LLM providers.
    Treat project source and runtime traces as private. Redact secrets before request construction and require explicit consent for external source/trace upload.
    Propose changes as safe relative-path artifacts; never claim that files were written.
    Explain assumptions and include deterministic tests for behavior changes.
  """.trimIndent()

  private val taskInstructions = mapOf(
    EkamAiTask.FEATURE_CONTRACT to """
      Design the smallest feature contract consistent with the supplied Ekam 1.0 API and feature
      requirements. Define immutable State, typed Intent, and optional Effect contracts. Do not add
      a public command contract. Return Kotlin source plus unresolved domain decisions.
    """.trimIndent(),
    EkamAiTask.STORE_IMPLEMENTATION to """
      Implement the feature with the canonical ekamStore DSL. Register synchronous on<Intent>
      handlers, use reduce { } for state changes, effect(...) for one-shot effects, and runAsync(...)
      for repository work. Handle every sealed intent branch and return a complete Kotlin store.
      Verify the exact factory signature and imports against the supplied source.
    """.trimIndent(),
    EkamAiTask.ASYNC_TASK to """
      Implement a tracked runAsync task for the supplied feature. Use a stable key and explicit
      concurrency policy, keep I/O in the task block, return typed result intents through send(...),
      propagate cancellation, and use a narrow retry predicate only when the operation is safe to repeat.
    """.trimIndent(),
    EkamAiTask.UNIT_TESTS to """
      Generate deterministic tests using the Ekam testing APIs and test patterns supplied in
      context. Cover normal behavior, failure, cancellation, retry, and relevant concurrency policy.
      Do not assume an API or test helper that is not present in the supplied source.
    """.trimIndent(),
    EkamAiTask.CONCURRENCY_ANALYSIS to """
      Analyze the configured policy, concurrency key, scheduling, cancellation propagation,
      result-intent dispatch, bounded queues, and state guards. Separate proven behavior from risks
      that need tests. Do not recommend a policy change without stating the intended business semantics.
    """.trimIndent(),
    EkamAiTask.TRACE_DIAGNOSIS to """
      Diagnose only what is supported by the supplied correlated runtime events and source context.
      Reconstruct event order using sequence numbers, not wall-clock timestamps alone. Distinguish
      StoreObserver asynchronous notifications, synchronous lifecycle callbacks, and single-consumer
      EkamStore.events. Separate confirmed causes from hypotheses and propose a focused regression test.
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
