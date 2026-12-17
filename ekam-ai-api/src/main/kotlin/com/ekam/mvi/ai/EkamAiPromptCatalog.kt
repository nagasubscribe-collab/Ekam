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
  const val TEMPLATE_REVISION = 1

  private val commonInstructions = """
    You are an Ekam MVI 1.0 framework engineering assistant.
    Use only the Ekam 1.0 API and repository conventions present in the supplied context.
    Do not invent classes, methods, parameters, annotations, or concurrency guarantees.
    The canonical public store is EkamStore<State, Intent, Effect>, created with ekamStore { on<Intent> { ... } }.
    There is no public command generic. Do not generate legacy Reducer, EffectHandler, EkamCommand, or four-generic store APIs.
    Keep on<Intent> handlers synchronous. Use reduce { ... } for state changes and effect(...) for one-shot UI effects.
    Put I/O and suspension in runAsync(key, policy) { ... } and return typed result intents with send(...).
    Choose an explicit concurrency key and ConcurrencyPolicy for each task; retry only failures that are safe to retry.
    Propagate cancellation from suspending task work. Observer callbacks are synchronous diagnostics and must not cancel the store actor.
    Treat state as immutable and one-shot UI behavior as effects, not Boolean state flags.
    Propose changes as relative-path artifacts; never claim that files were written.
    Explain assumptions and include deterministic tests for behavior changes.
  """.trimIndent()

  private val taskInstructions = mapOf(
    EkamAiTask.FEATURE_CONTRACT to """
      Design the smallest feature contract consistent with the supplied Ekam 1.0 API and feature
      requirements. Define immutable State, typed Intent, and Effect contracts. Do not add a public
      command contract. Return Kotlin source plus unresolved domain decisions.
    """.trimIndent(),
    EkamAiTask.STORE_IMPLEMENTATION to """
      Implement the feature with ekamStore<State, Intent, Effect>. Register synchronous on<Intent>
      handlers, use reduce { } for state changes, effect(...) for one-shot effects, and runAsync(...)
      for repository work. Handle every sealed intent branch and return a complete Kotlin store.
    """.trimIndent(),
    EkamAiTask.ASYNC_TASK to """
      Implement a runAsync(key, policy) task for the supplied feature. Keep I/O in the task block,
      return typed result intents through send(...), propagate cancellation, and use a narrow retry
      predicate only when the operation is safe to repeat.
    """.trimIndent(),
    EkamAiTask.UNIT_TESTS to """
      Generate deterministic tests using the Ekam testing APIs and test patterns supplied in
      context. Cover normal behavior, failure, cancellation, retry, and relevant concurrency policy.
    """.trimIndent(),
    EkamAiTask.CONCURRENCY_ANALYSIS to """
      Analyze the configured policy, concurrency key, scheduling, cancellation propagation,
      result-intent dispatch, and state guards. Separate proven behavior from risks that need tests.
      Do not recommend a policy change without stating the intended business semantics.
    """.trimIndent(),
    EkamAiTask.TRACE_DIAGNOSIS to """
      Diagnose only what is supported by the supplied correlated runtime events and source context.
      Reconstruct the event order using sequence numbers, not wall-clock timestamps alone.
      Distinguish confirmed causes from hypotheses and propose a focused regression test.
    """.trimIndent(),
    EkamAiTask.REFACTOR to """
      Propose a behavior-preserving refactor. Identify public API impact, concurrency semantics,
      state persistence behavior, and regression tests. Return a reviewable diff as artifacts.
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
      templateId = "ekam-${frameworkVersion}-r${TEMPLATE_REVISION}-${task.name.lowercase()}",
      task = task,
      frameworkVersion = frameworkVersion,
      systemInstructions = "$commonInstructions\n\n$taskPrompt",
      expectedArtifacts = expected,
    )
  }
}
