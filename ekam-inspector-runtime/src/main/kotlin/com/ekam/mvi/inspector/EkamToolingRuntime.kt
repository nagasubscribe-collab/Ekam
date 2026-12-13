package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamToolingObserver
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.ToolingSession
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

  private val safeSink = RedactingToolingEventSink(
    delegate = buffer,
    redactor = ToolingTextRedactor { value ->
      value.replace(
        Regex("""(?i)\b(authorization|token|password|secret|api[_-]?key)\b\s*[:=]\s*("[^"]*"|'[^']*'|[^,\s]+)"""),
        "${'
      )
    },
  )

  val observer: StoreObserver = EkamToolingObserver(
    session = ToolingSession(
      sessionId = UUID.randomUUID().toString(),
      frameworkVersion = "1.0.0",
      startedAtEpochMs = System.currentTimeMillis(),
    ),
    sink = safeSink,
  )

  /** Clears the process-local recording and its eviction counter. */
  fun clear() = buffer.clear()
}
}1=[REDACTED]",
      )
    },
  )

  val observer: StoreObserver = EkamToolingObserver(
    session = ToolingSession(
      sessionId = UUID.randomUUID().toString(),
      frameworkVersion = "1.0.0",
      startedAtEpochMs = System.currentTimeMillis(),
    ),
    sink = safeSink,
  )

  /** Clears the process-local recording and its eviction counter. */
  fun clear() = buffer.clear()
}
