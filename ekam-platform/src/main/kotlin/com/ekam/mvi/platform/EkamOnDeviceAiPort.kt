package com.ekam.mvi.platform

import android.os.Build
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EffectHandler
import com.ekam.mvi.core.EkamCommand
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.Reducer
import com.ekam.mvi.core.noChange
import com.ekam.mvi.core.withCommand
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.sqrt

// ---------------------------------------------------------------------------
// Port 15: On-Device AI (ML Kit Gemini Nano via AICore API 26+ + Local NLP Hybrid Fallback)
// ---------------------------------------------------------------------------

/**
 * Availability state of an on-device AI engine backed by [EkamOnDeviceAi].
 *
 * Used by UI and store logic to decide whether prompts can run immediately, need a one-time
 * model download, or should fall back to an alternative local engine.
 *
 * @property engineName Human-readable name of the engine reporting this status.
 */
sealed interface OnDeviceAiStatus {
  val engineName: String

  /** The on-device model is installed and ready to serve inference requests immediately. */
  data class Available(override val engineName: String) : OnDeviceAiStatus

  /** The hardware supports this engine, but model weights must be downloaded before inference. */
  data class Downloadable(override val engineName: String) : OnDeviceAiStatus

  /**
   * Model weights are actively downloading onto the device.
   *
   * @property bytesDownloaded Cumulative number of bytes downloaded so far.
   */
  data class Downloading(override val engineName: String, val bytesDownloaded: Long = 0L) : OnDeviceAiStatus

  /**
   * This engine cannot run on the current device or OS level.
   *
   * @property reason Diagnostic explanation of why the engine is unavailable.
   */
  data class Unavailable(override val engineName: String, val reason: String) : OnDeviceAiStatus
}

/**
 * Incremental progress events emitted by [EkamOnDeviceAi.downloadModel].
 */
sealed interface ModelDownloadProgress {
  /** Model weight download has been accepted and initiated by the runtime. */
  data object Started : ModelDownloadProgress

  /**
   * Download progress update.
   *
   * @property bytesDownloaded Cumulative bytes downloaded so far.
   */
  data class Progress(val bytesDownloaded: Long) : ModelDownloadProgress

  /** Model download completed and the engine is ready for warmup/inference. */
  data object Completed : ModelDownloadProgress

  /**
   * Model download terminated unsuccessfully.
   *
   * @property reason Human-readable failure reason.
   */
  data class Failed(val reason: String) : ModelDownloadProgress
}

/**
 * Parameters configuring a single on-device text generation request.
 *
 * @property prompt Input prompt text supplied to the model.
 * @property temperature Sampling temperature controlling output randomness (`0.0f` = deterministic).
 * @property topK Maximum number of highest-probability tokens considered at each decoding step.
 * @property maxOutputTokens Soft ceiling on generated output tokens.
 * @property seed Optional random seed for reproducible decoding when supported by the backend.
 */
data class OnDevicePromptRequest(
  val prompt: String,
  val temperature: Float = 0.2f,
  val topK: Int = 10,
  val maxOutputTokens: Int = 256,
  val seed: Int? = null,
)

/**
 * Result of a completed non-streaming on-device prompt generation.
 *
 * @property text Generated text returned by the engine.
 * @property engineName Name of the engine that actually produced the output.
 * @property latencyMs Wall-clock inference latency in milliseconds.
 */
data class OnDevicePromptResponse(
  val text: String,
  val engineName: String,
  val latencyMs: Long,
)

/**
 * Incremental token or phrase emitted by [EkamOnDeviceAi.generateTextStream].
 *
 * @property deltaText Incremental text fragment to append to the accumulated output.
 * @property engineName Name of the engine producing this stream chunk.
 * @property isFinal `true` on the terminal chunk signalling that streaming has completed.
 */
data class OnDeviceStreamChunk(
  val deltaText: String,
  val engineName: String,
  val isFinal: Boolean = false,
)

/**
 * Zero-shot text classification result returned by [EkamOnDeviceAi.classify].
 *
 * @property topLabel Label with the highest confidence score.
 * @property scores Normalized confidence scores keyed by candidate label.
 * @property engineName Name of the engine that performed the classification.
 */
data class OnDeviceClassification(
  val topLabel: String,
  val scores: Map<String, Float>,
  val engineName: String,
)

/**
 * Pluggable On-Device AI port (Port 15 of [EkamPlatform]).
 *
 * Abstracts hardware-accelerated local inference (such as Google ML Kit GenAI / Gemini Nano via
 * Android AICore, MediaPipe LLM, LiteRT, or ExecuTorch) as well as deterministic statistical NLP
 * fallbacks so feature stores can invoke local AI without coupling to vendor SDKs.
 *
 * @see MlKitGeminiNanoOnDeviceAi
 * @see LocalOnDeviceNlpAi
 * @see HybridOnDeviceAi
 * @see createOnDeviceAiChildStore
 */
interface EkamOnDeviceAi {
  /** Human-readable name identifying the currently active inference engine. */
  val engineName: String

  /** Checks whether this engine is ready, downloadable, downloading, or unavailable on the device. */
  suspend fun checkAvailability(): OnDeviceAiStatus

  /** Initiates an on-device model download and streams [ModelDownloadProgress] updates. */
  fun downloadModel(): Flow<ModelDownloadProgress>

  /** Optional hook to pre-load model weights into memory ahead of user interaction. */
  suspend fun warmup() {}

  /** Generates a complete text response for [request] in a single suspending call. */
  suspend fun generateText(request: OnDevicePromptRequest): EkamResult<OnDevicePromptResponse>

  /** Streams incremental [OnDeviceStreamChunk] values for [request] until a final chunk is emitted. */
  fun generateTextStream(request: OnDevicePromptRequest): Flow<OnDeviceStreamChunk>

  /**
   * Summarizes [text] into at most [maxBullets] concise bullet points.
   *
   * @param text Source passage to summarize.
   * @param maxBullets Maximum number of bullet points to return.
   */
  suspend fun summarize(text: String, maxBullets: Int = 3): EkamResult<List<String>>

  /**
   * Classifies [text] against the provided candidate [labels].
   *
   * @param text Input text to classify.
   * @param labels Non-empty list of candidate labels.
   */
  suspend fun classify(text: String, labels: List<String>): EkamResult<OnDeviceClassification>

  /** Releases any native model handles or AICore bindings held by this engine. */
  fun close() {}
}

/**
 * Google ML Kit GenAI Prompt API adapter powered by Gemini Nano running inside Android AICore.
 *
 * Safely guards all AICore access behind `Build.VERSION.SDK_INT >= Build.VERSION_CODES.O` (API 26)
 * so applications targeting `minSdk = 24` compile cleanly and degrade gracefully on older OS levels
 * or emulators without AICore.
 *
 * @see HybridOnDeviceAi for automatic fallback to [LocalOnDeviceNlpAi].
 */
class MlKitGeminiNanoOnDeviceAi : EkamOnDeviceAi {
  override val engineName: String = "Gemini Nano (ML Kit AICore)"

  @Volatile
  private var model: GenerativeModel? = null

  private fun getOrCreateModel(): GenerativeModel? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
    return model ?: synchronized(this) {
      model ?: runCatching { Generation.getClient() }.getOrNull().also { model = it }
    }
  }

  override suspend fun checkAvailability(): OnDeviceAiStatus {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
      return OnDeviceAiStatus.Unavailable(engineName, "Requires Android 8.0 (API 26) or higher")
    }
    val client = getOrCreateModel()
      ?: return OnDeviceAiStatus.Unavailable(engineName, "AICore client unavailable on this device")

    return runCatching {
      when (client.checkStatus()) {
        FeatureStatus.AVAILABLE -> OnDeviceAiStatus.Available(engineName)
        FeatureStatus.DOWNLOADABLE -> OnDeviceAiStatus.Downloadable(engineName)
        FeatureStatus.DOWNLOADING -> OnDeviceAiStatus.Downloading(engineName)
        else -> OnDeviceAiStatus.Unavailable(engineName, "Gemini Nano not provisioned on this device/emulator")
      }
    }.getOrElse { err ->
      OnDeviceAiStatus.Unavailable(engineName, err.message ?: "AICore status check failed")
    }
  }

  override fun downloadModel(): Flow<ModelDownloadProgress> = flow {
    val client = getOrCreateModel()
    if (client == null) {
      emit(ModelDownloadProgress.Failed("AICore not available on this device"))
      return@flow
    }
    runCatching {
      client.download().collect { status ->
        when (status) {
          is DownloadStatus.DownloadStarted -> emit(ModelDownloadProgress.Started)
          is DownloadStatus.DownloadProgress -> emit(ModelDownloadProgress.Progress(status.totalBytesDownloaded))
          DownloadStatus.DownloadCompleted -> emit(ModelDownloadProgress.Completed)
          is DownloadStatus.DownloadFailed -> emit(ModelDownloadProgress.Failed(status.e.message ?: "Download failed"))
        }
      }
    }.onFailure { err ->
      emit(ModelDownloadProgress.Failed(err.message ?: "Model download failed"))
    }
  }

  override suspend fun warmup() {
    runCatching { getOrCreateModel()?.warmup() }
  }

  override suspend fun generateText(request: OnDevicePromptRequest): EkamResult<OnDevicePromptResponse> {
    val client = getOrCreateModel()
      ?: return EkamResult.Failure(EkamError("AI_UNAVAILABLE", "Gemini Nano unavailable"))
    val start = System.currentTimeMillis()
    return runCatching {
      val response = client.generateContent(
        generateContentRequest(TextPart(request.prompt)) {
          temperature = request.temperature
          topK = request.topK
          maxOutputTokens = request.maxOutputTokens
          request.seed?.let { seed = it }
        },
      )
      val text = response.candidates.firstOrNull()?.text.orEmpty()
      EkamResult.Success(OnDevicePromptResponse(text, engineName, System.currentTimeMillis() - start))
    }.getOrElse { err ->
      EkamResult.Failure(EkamError("AI_INFERENCE_FAILED", err.message ?: "Gemini Nano inference error", cause = err))
    }
  }

  override fun generateTextStream(request: OnDevicePromptRequest): Flow<OnDeviceStreamChunk> = flow {
    val client = getOrCreateModel() ?: return@flow
    client.generateContentStream(
      generateContentRequest(TextPart(request.prompt)) {
        temperature = request.temperature
        topK = request.topK
        maxOutputTokens = request.maxOutputTokens
        request.seed?.let { seed = it }
      },
    ).collect { chunk ->
      val delta = chunk.candidates.firstOrNull()?.text.orEmpty()
      if (delta.isNotEmpty()) {
        emit(OnDeviceStreamChunk(deltaText = delta, engineName = engineName, isFinal = false))
      }
    }
    emit(OnDeviceStreamChunk(deltaText = "", engineName = engineName, isFinal = true))
  }

  override suspend fun summarize(text: String, maxBullets: Int): EkamResult<List<String>> {
    val prompt = "Summarize the following text in up to $maxBullets concise bullet points:\n\n$text"
    return generateText(OnDevicePromptRequest(prompt = prompt, temperature = 0.1f)).map { resp ->
      resp.text.lines()
        .map { it.trim().removePrefix("-").removePrefix("*").removePrefix("•").trim() }
        .filter { it.isNotBlank() }
        .take(maxBullets)
    }
  }

  override suspend fun classify(text: String, labels: List<String>): EkamResult<OnDeviceClassification> {
    val prompt = "Classify this text into exactly one label from [${labels.joinToString()}]. Reply with only the label.\nText: $text"
    return generateText(OnDevicePromptRequest(prompt = prompt, temperature = 0.0f)).map { resp ->
      val matched = labels.firstOrNull { resp.text.contains(it, ignoreCase = true) } ?: labels.first()
      OnDeviceClassification(
        topLabel = matched,
        scores = labels.associateWith { if (it == matched) 0.92f else 0.08f / (labels.size - 1).coerceAtLeast(1) },
        engineName = engineName,
      )
    }
  }

  override fun close() {
    runCatching { model?.close() }
    model = null
  }
}

/**
 * Zero-network, 100% local on-device statistical NLP engine that runs deterministically on every
 * Android API 24+ device, emulator, and JVM unit test.
 *
 * Implements extractive term-frequency sentence ranking for [summarize], lexical + domain-hint
 * scoring for [classify], and simulated token streaming for [generateTextStream].
 */
class LocalOnDeviceNlpAi : EkamOnDeviceAi {
  override val engineName: String = "Local On-Device NLP"

  override suspend fun checkAvailability(): OnDeviceAiStatus = OnDeviceAiStatus.Available(engineName)

  override fun downloadModel(): Flow<ModelDownloadProgress> = flow {
    emit(ModelDownloadProgress.Completed)
  }

  override suspend fun generateText(request: OnDevicePromptRequest): EkamResult<OnDevicePromptResponse> {
    val start = System.currentTimeMillis()
    delay(80L)
    val reply = synthesizeLocalResponse(request.prompt)
    return EkamResult.Success(OnDevicePromptResponse(reply, engineName, System.currentTimeMillis() - start))
  }

  override fun generateTextStream(request: OnDevicePromptRequest): Flow<OnDeviceStreamChunk> = flow {
    val tokens = synthesizeLocalResponse(request.prompt).split(" ")
    tokens.forEachIndexed { idx, word ->
      val suffix = if (idx < tokens.lastIndex) " " else ""
      emit(OnDeviceStreamChunk(deltaText = word + suffix, engineName = engineName, isFinal = false))
      delay(28L)
    }
    emit(OnDeviceStreamChunk(deltaText = "", engineName = engineName, isFinal = true))
  }

  override suspend fun summarize(text: String, maxBullets: Int): EkamResult<List<String>> {
    val sentences = text
      .split(Regex("(?<=[.!?])\\s+|\\n+"))
      .map { it.trim() }
      .filter { it.length > 10 }

    if (sentences.isEmpty()) {
      return EkamResult.Success(listOf(text.trim().take(120).ifBlank { "No content to summarize." }))
    }
    if (sentences.size <= maxBullets) {
      return EkamResult.Success(sentences)
    }

    val termFreq = mutableMapOf<String, Int>()
    val stopWords = setOf("the", "and", "for", "with", "that", "this", "from", "are", "was", "were", "into", "your")
    sentences.forEach { sentence ->
      tokenize(sentence).filter { it.length > 2 && it !in stopWords }.forEach { token ->
        termFreq[token] = (termFreq[token] ?: 0) + 1
      }
    }

    val ranked = sentences.mapIndexed { idx, sentence ->
      val tokens = tokenize(sentence).filter { it.length > 2 && it !in stopWords }
      val score = if (tokens.isEmpty()) 0.0 else tokens.sumOf { termFreq[it] ?: 0 }.toDouble() / sqrt(tokens.size.toDouble())
      Triple(idx, sentence, score + if (idx == 0) 0.5 else 0.0)
    }.sortedByDescending { it.third }
      .take(maxBullets)
      .sortedBy { it.first }
      .map { it.second }

    return EkamResult.Success(ranked)
  }

  override suspend fun classify(text: String, labels: List<String>): EkamResult<OnDeviceClassification> {
    if (labels.isEmpty()) {
      return EkamResult.Failure(EkamError("INVALID_LABELS", "At least one label is required"))
    }
    val textTokens = tokenize(text).toSet()
    val domainHints = mapOf(
      "bug" to setOf("crash", "error", "fail", "broken", "slow", "freeze", "500", "null", "drop", "bug"),
      "feature" to setOf("add", "wish", "support", "plugin", "export", "flag", "dark", "feature", "new"),
      "praise" to setOf("love", "great", "fast", "clean", "smooth", "awesome", "best", "excellent", "amazing"),
      "brew" to setOf("pour", "espresso", "grind", "roast", "floral", "citrus", "chocolate", "bean", "filter"),
      "order" to setOf("cart", "checkout", "ship", "delivery", "pay", "refund", "receipt", "order"),
    )

    val rawScores = labels.associateWith { label ->
      val labelTokens = tokenize(label).toSet()
      val hintTokens = domainHints.entries
        .filter { (hintKey, _) -> label.contains(hintKey, ignoreCase = true) }
        .flatMap { it.value }
        .toSet()
      val overlap = textTokens.intersect(labelTokens + hintTokens).size.toFloat()
      0.15f + overlap
    }
    val total = rawScores.values.sum().coerceAtLeast(0.01f)
    val normalized = rawScores.mapValues { (_, v) -> v / total }
    val top = normalized.maxByOrNull { it.value }?.key ?: labels.first()
    return EkamResult.Success(OnDeviceClassification(topLabel = top, scores = normalized, engineName = engineName))
  }

  private fun tokenize(input: String): List<String> =
    input.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }

  private fun synthesizeLocalResponse(prompt: String): String {
    val lower = prompt.lowercase()
    return when {
      lower.contains("ethiopia") || lower.contains("yirgacheffe") || lower.contains("floral") ->
        "On-Device Barista Tip: Brew at 93°C with a medium-fine V60 pour-over (1:16 ratio, 2:45 total time) to highlight jasmine aromatics and bright bergamot acidity."
      lower.contains("colombia") || lower.contains("espresso") || lower.contains("caramel") ->
        "On-Device Barista Tip: Pull at 9 bars with 18g in / 36g out over 28 seconds at 92°C for syrupy brown-sugar sweetness and velvety crema."
      lower.contains("sumatra") || lower.contains("dark") || lower.contains("french") ->
        "On-Device Barista Tip: Use a coarse grind in a French Press (1:14 ratio, 4-minute steep) to emphasize dark cocoa body and cedar spice."
      lower.contains("trace") || lower.contains("mvi") || lower.contains("intent") ->
        "On-Device Trace Insight: State transitions remain deterministic and single-threaded inside the pure Reducer. Check Latest/Drop command events for superseded or deduplicated async requests."
      else ->
        "On-Device Local AI: Processed '${prompt.trim().take(64)}' privately on-device with zero network calls. Connect a Pixel/AICore device to accelerate with Gemini Nano automatically."
    }
  }
}

/**
 * Hybrid On-Device AI router that prefers [primary] (e.g., hardware Gemini Nano via ML Kit AICore)
 * when available and falls back transparently to [fallback] (e.g., [LocalOnDeviceNlpAi]) on
 * emulators, older Android versions, or whenever primary inference fails.
 *
 * @param primary Preferred hardware-accelerated engine checked first on every call.
 * @param fallback Always-available local engine used when [primary] is unavailable or fails.
 */
class HybridOnDeviceAi(
  private val primary: EkamOnDeviceAi = MlKitGeminiNanoOnDeviceAi(),
  private val fallback: EkamOnDeviceAi = LocalOnDeviceNlpAi(),
) : EkamOnDeviceAi {

  @Volatile
  private var activeEngine: String = fallback.engineName

  override val engineName: String
    get() = activeEngine

  /**
   * Queries the underlying [primary] engine directly without applying fallback resolution.
   *
   * Useful for diagnostics and developer screens that want to display hardware AICore status
   * alongside the active fallback engine.
   */
  suspend fun inspectPrimaryStatus(): OnDeviceAiStatus = primary.checkAvailability()

  private suspend fun resolveEngine(): EkamOnDeviceAi {
    val status = primary.checkAvailability()
    return if (status is OnDeviceAiStatus.Available) {
      activeEngine = primary.engineName
      primary
    } else {
      activeEngine = "${fallback.engineName} (Gemini Nano fallback)"
      fallback
    }
  }

  override suspend fun checkAvailability(): OnDeviceAiStatus {
    val primaryStatus = primary.checkAvailability()
    return if (primaryStatus is OnDeviceAiStatus.Available) {
      activeEngine = primary.engineName
      primaryStatus
    } else {
      activeEngine = "${fallback.engineName} (Gemini Nano fallback)"
      OnDeviceAiStatus.Available(activeEngine)
    }
  }

  override fun downloadModel(): Flow<ModelDownloadProgress> = primary.downloadModel()

  override suspend fun warmup() {
    resolveEngine().warmup()
  }

  override suspend fun generateText(request: OnDevicePromptRequest): EkamResult<OnDevicePromptResponse> {
    val engine = resolveEngine()
    val res = engine.generateText(request)
    return if (res is EkamResult.Success) {
      res.map { it.copy(engineName = activeEngine) }
    } else if (engine !== fallback) {
      activeEngine = "${fallback.engineName} (Gemini Nano fallback)"
      fallback.generateText(request).map { it.copy(engineName = activeEngine) }
    } else {
      res
    }
  }

  override fun generateTextStream(request: OnDevicePromptRequest): Flow<OnDeviceStreamChunk> = flow {
    val engine = resolveEngine()
    engine.generateTextStream(request).collect { chunk ->
      emit(chunk.copy(engineName = activeEngine))
    }
  }

  override suspend fun summarize(text: String, maxBullets: Int): EkamResult<List<String>> =
    resolveEngine().summarize(text, maxBullets)

  override suspend fun classify(text: String, labels: List<String>): EkamResult<OnDeviceClassification> =
    resolveEngine().classify(text, labels).map { it.copy(engineName = activeEngine) }

  override fun close() {
    primary.close()
    fallback.close()
  }
}

/**
 * MVI contract for the reusable On-Device AI child store created by [createOnDeviceAiChildStore].
 *
 * Supports streaming prompt generation with [ConcurrencyPolicy.Latest] cancellation, extractive
 * summarization, and zero-shot label classification.
 */
@EkamExperimentalApi
object OnDeviceAiContract {
  /**
   * Immutable state snapshot of an on-device AI session.
   *
   * @property status Current availability status of the active AI engine.
   * @property primaryHardwareStatus Diagnostic note describing hardware AICore/Gemini Nano availability.
   * @property activeEngine Display name of the engine currently serving requests.
   * @property promptInput Latest user prompt text.
   * @property streamedOutput Accumulated text received from the current or most recent stream.
   * @property isStreaming `true` while incremental chunks are still arriving.
   * @property summaryBullets Most recent bullet-point summary output.
   * @property classification Most recent label classification result, if any.
   * @property errorMessage User-facing error message from the last failed AI operation, or `null`.
   */
  data class State(
    val status: OnDeviceAiStatus = OnDeviceAiStatus.Unavailable("Checking...", "Initializing"),
    val primaryHardwareStatus: String = "Checking AICore...",
    val activeEngine: String = "Local On-Device NLP",
    val promptInput: String = "",
    val streamedOutput: String = "",
    val isStreaming: Boolean = false,
    val summaryBullets: List<String> = emptyList(),
    val classification: OnDeviceClassification? = null,
    val errorMessage: String? = null,
  ) : EkamState

  /** User actions and internal async results handled by the on-device AI child store. */
  sealed interface Intent : EkamIntent {
    /** Re-checks engine availability and hardware AICore status. */
    data object CheckAvailability : Intent

    /** Updates [State.promptInput] as the user edits the prompt field. */
    data class PromptChanged(val text: String) : Intent

    /** Starts streaming text generation for [prompt], cancelling any prior active stream. */
    data class GenerateStream(val prompt: String) : Intent

    /** Requests extractive bullet summarization of [text]. */
    data class SummarizeText(val text: String) : Intent

    /** Requests zero-shot classification of [text] across [labels]. */
    data class ClassifyText(val text: String, val labels: List<String>) : Intent

    /** Internal result emitted after [Command.CheckStatus] completes. */
    data class StatusResolved(val status: OnDeviceAiStatus, val hardwareNote: String) : Intent

    /** Internal result emitted for each [OnDeviceStreamChunk] produced by [Command.StreamPrompt]. */
    data class StreamChunkReceived(val chunk: OnDeviceStreamChunk) : Intent

    /** Internal result emitted when [Command.RunSummarize] succeeds. */
    data class SummaryReady(val bullets: List<String>) : Intent

    /** Internal result emitted when [Command.RunClassify] succeeds. */
    data class ClassificationReady(val result: OnDeviceClassification) : Intent

    /** Internal error intent emitted when any AI command fails. */
    data class Failed(val message: String) : Intent
  }

  /** Asynchronous AI commands executed by the child store's [EffectHandler]. */
  sealed interface Command : EkamCommand {
    /** Queries engine availability with [ConcurrencyPolicy.Drop] to avoid duplicate probes. */
    data object CheckStatus : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Drop
      override val concurrencyKey = "ai_status"
    }

    /** Streams prompt output using [ConcurrencyPolicy.Latest] so newer prompts cancel stale streams. */
    data class StreamPrompt(val prompt: String) : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Latest
      override val concurrencyKey = "ai_stream"
    }

    /** Runs text summarization using [ConcurrencyPolicy.Latest]. */
    data class RunSummarize(val text: String) : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Latest
      override val concurrencyKey = "ai_summarize"
    }

    /** Runs text classification using [ConcurrencyPolicy.Latest]. */
    data class RunClassify(val text: String, val labels: List<String>) : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Latest
      override val concurrencyKey = "ai_classify"
    }
  }

  /** One-shot effects emitted by the on-device AI child store. */
  sealed interface Effect : EkamEffect {
    /** Emitted once a streaming generation finishes with the full accumulated [output]. */
    data class GenerationCompleted(val output: String) : Effect
  }
}

/**
 * Creates a reusable drop-in [EkamStore] for on-device AI streaming, summarization, and classification.
 *
 * The store bootstraps with [OnDeviceAiContract.Command.CheckStatus] and automatically closes the
 * underlying [ai] engine when [EkamStore.close] is invoked. Attach it to a parent feature store
 * via `connectChild` or observe it directly from Compose.
 *
 * @param ai On-device AI engine implementation (e.g., [HybridOnDeviceAi] or [LocalOnDeviceNlpAi]).
 * @param scope Parent [CoroutineScope] governing the child store's lifecycle.
 * @param name Diagnostic store name shown in Ekam Inspector traces.
 * @return A configured [EkamStore] managing [OnDeviceAiContract.State].
 */
@EkamExperimentalApi
fun createOnDeviceAiChildStore(
  ai: EkamOnDeviceAi,
  scope: CoroutineScope,
  name: String = "OnDeviceAiStore",
): EkamStore<OnDeviceAiContract.State, OnDeviceAiContract.Intent, OnDeviceAiContract.Command, OnDeviceAiContract.Effect> {
  val reducer = Reducer<OnDeviceAiContract.State, OnDeviceAiContract.Intent, OnDeviceAiContract.Command, OnDeviceAiContract.Effect> { state, intent ->
    when (intent) {
      OnDeviceAiContract.Intent.CheckAvailability ->
        state.withCommand(OnDeviceAiContract.Command.CheckStatus)

      is OnDeviceAiContract.Intent.PromptChanged ->
        state.copy(promptInput = intent.text).noChange()

      is OnDeviceAiContract.Intent.GenerateStream ->
        state.copy(
          promptInput = intent.prompt,
          streamedOutput = "",
          isStreaming = true,
          errorMessage = null,
        ).withCommand(OnDeviceAiContract.Command.StreamPrompt(intent.prompt))

      is OnDeviceAiContract.Intent.SummarizeText ->
        state.copy(errorMessage = null).withCommand(OnDeviceAiContract.Command.RunSummarize(intent.text))

      is OnDeviceAiContract.Intent.ClassifyText ->
        state.copy(errorMessage = null).withCommand(OnDeviceAiContract.Command.RunClassify(intent.text, intent.labels))

      is OnDeviceAiContract.Intent.StatusResolved ->
        state.copy(
          status = intent.status,
          primaryHardwareStatus = intent.hardwareNote,
          activeEngine = intent.status.engineName,
        ).noChange()

      is OnDeviceAiContract.Intent.StreamChunkReceived -> {
        val nextText = state.streamedOutput + intent.chunk.deltaText
        val done = intent.chunk.isFinal
        com.ekam.mvi.core.transition(
          state = state.copy(
            streamedOutput = nextText,
            isStreaming = !done,
            activeEngine = intent.chunk.engineName,
          ),
          effects = if (done) listOf(OnDeviceAiContract.Effect.GenerationCompleted(nextText)) else emptyList(),
        )
      }

      is OnDeviceAiContract.Intent.SummaryReady ->
        state.copy(summaryBullets = intent.bullets).noChange()

      is OnDeviceAiContract.Intent.ClassificationReady ->
        state.copy(classification = intent.result, activeEngine = intent.result.engineName).noChange()

      is OnDeviceAiContract.Intent.Failed ->
        state.copy(isStreaming = false, errorMessage = intent.message).noChange()
    }
  }

  val handler = object : EffectHandler<OnDeviceAiContract.Command, OnDeviceAiContract.Intent> {
    override suspend fun handle(
      command: OnDeviceAiContract.Command,
      emit: suspend (OnDeviceAiContract.Intent) -> Unit,
    ) {
      when (command) {
        OnDeviceAiContract.Command.CheckStatus -> {
          val status = ai.checkAvailability()
          val hwNote = if (ai is HybridOnDeviceAi) {
            when (val hw = ai.inspectPrimaryStatus()) {
              is OnDeviceAiStatus.Available -> "Gemini Nano Ready (AICore)"
              is OnDeviceAiStatus.Downloadable -> "Gemini Nano Downloadable"
              is OnDeviceAiStatus.Downloading -> "Gemini Nano Downloading"
              is OnDeviceAiStatus.Unavailable -> "AICore Unavailable (${hw.reason}) -> Using Local NLP"
            }
          } else {
            status.engineName
          }
          emit(OnDeviceAiContract.Intent.StatusResolved(status, hwNote))
        }

        is OnDeviceAiContract.Command.StreamPrompt -> {
          ai.generateTextStream(OnDevicePromptRequest(command.prompt)).collect { chunk ->
            emit(OnDeviceAiContract.Intent.StreamChunkReceived(chunk))
          }
        }

        is OnDeviceAiContract.Command.RunSummarize -> {
          when (val res = ai.summarize(command.text)) {
            is EkamResult.Success -> emit(OnDeviceAiContract.Intent.SummaryReady(res.value))
            is EkamResult.Failure -> emit(OnDeviceAiContract.Intent.Failed(res.error.message))
          }
        }

        is OnDeviceAiContract.Command.RunClassify -> {
          when (val res = ai.classify(command.text, command.labels)) {
            is EkamResult.Success -> emit(OnDeviceAiContract.Intent.ClassificationReady(res.value))
            is EkamResult.Failure -> emit(OnDeviceAiContract.Intent.Failed(res.error.message))
          }
        }
      }
    }

    override fun onError(command: OnDeviceAiContract.Command, throwable: Throwable): OnDeviceAiContract.Intent =
      OnDeviceAiContract.Intent.Failed(throwable.message ?: "On-device AI error")
  }

  return object : EkamStore<OnDeviceAiContract.State, OnDeviceAiContract.Intent, OnDeviceAiContract.Command, OnDeviceAiContract.Effect>(
    name = name,
    initialState = OnDeviceAiContract.State(),
    reducer = reducer,
    effectHandler = handler,
    parentScope = scope,
    bootstrapCommands = listOf(OnDeviceAiContract.Command.CheckStatus),
  ) {
    override fun close() {
      ai.close()
      super.close()
    }
  }
}
