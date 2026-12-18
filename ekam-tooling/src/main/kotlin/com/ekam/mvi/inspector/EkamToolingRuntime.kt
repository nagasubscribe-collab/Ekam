package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.inspector.EkamToolingObserver
import com.ekam.mvi.inspector.ToolingSession
import java.util.UUID

/**
 * Process-local tooling session for the sample application and embedded Inspector.
 *
 * Applications can instead construct their own session, buffer, redactor, and observer. This
 * convenience registry is opt-in at the store-construction site; it does not instrument every
 * EkamStore automatically.
 */
@OptIn(EkamExperimentalApi::class)
object EkamToolingRuntime {
  private val buffer = BoundedToolingEventBuffer(maxEvents = 2_000)

  val events = buffer.events
  val droppedEventCount = buffer.droppedEventCount

  private val sensitiveAssignment = Regex(
    """(?i)\b(authorization|token|password|secret|api[_-]?key)\b\s*[:=]\s*("[^"]*"|'[^']*'|[^,\s]+)""",
  )
  private val safeSink = RedactingToolingEventSink(
    delegate = buffer,
    redactor = ToolingTextRedactor { value ->
      sensitiveAssignment.replace(value) { match ->
        "${match.groupValues[1]}=[REDACTED]"
      }
    },
  )

  private val timeTravelController = TimeTravelController()
  private val toolingObserver = EkamToolingObserver(
    session = ToolingSession(
      sessionId = UUID.randomUUID().toString(),
      frameworkVersion = "1.0.0",
      startedAtEpochMs = System.currentTimeMillis(),
    ),
    sink = safeSink,
  )
  private val strictModeValidator = StrictModeValidator(
    onWarning = { warning ->
      timeTravelController.onStrictModeWarning(warning)
      toolingObserver.onStrictModeWarning(warning)
    },
  )

  /** One opt-in observer that enables trace history, strict-mode diagnostics, and protocol export. */
  val observer = CompositeStoreObserver(
    listOf(timeTravelController, strictModeValidator, toolingObserver),
  )

  /** Clears the process-local recording and its eviction counter. */
  fun clear() = buffer.clear()
}
