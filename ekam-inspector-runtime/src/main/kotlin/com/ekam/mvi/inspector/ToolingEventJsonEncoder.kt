package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.inspector.ToolingEventEnvelope
import com.ekam.mvi.inspector.ToolingEventPayload

/**
 * Encodes protocol events as one-line JSON objects for local tooling transports.
 *
 * This deliberately avoids a JSON runtime dependency in the JVM runtime module. The encoder is
 * the single wire-format boundary; protocol objects remain transport-neutral.
 */
@OptIn(EkamExperimentalApi::class)
object ToolingEventJsonEncoder {
  fun encode(event: ToolingEventEnvelope): String = buildString {
    append('{')
    field("frameType", "event")
    append(',')
    field("protocolVersion", event.protocolVersion)
    append(',')
    field("sessionId", event.sessionId)
    append(',')
    field("sequence", event.sequence)
    append(',')
    field("eventId", event.eventId)
    append(',')
    field("occurredAtEpochMs", event.occurredAtEpochMs)
    append(',')
    field("storeId", event.storeId)
    append(',')
    field("kind", event.kind.name)
    event.correlationId?.let {
      append(',')
      field("correlationId", it)
    }
    append(",\"payload\":")
    when (val payload = event.payload) {
      is ToolingEventPayload.IntentReceived -> {
        append('{')
        field("type", "intent")
        append(',')
        field("intentType", payload.intentType)
        append(',')
        field("summary", payload.summary)
        append('}')
      }
      is ToolingEventPayload.TransitionCommitted -> {
        append('{')
        field("type", "transition")
        append(',')
        append("\"transitionIndex\":")
        payload.transitionIndex?.let { append(it) } ?: append("null")
        append(',')
        field("intentSummary", payload.intentSummary)
        append(",\"changedFields\":[")
        payload.changedFields.forEachIndexed { index, value ->
          if (index > 0) append(',')
          string(value)
        }
        append("],")
        field("reducerDurationMicros", payload.reducerDurationMicros)
        append('}')
      }
      is ToolingEventPayload.CommandLifecycle -> {
        append('{')
        field("type", "command")
        append(',')
        field("commandId", payload.commandId)
        append(',')
        field("commandType", payload.commandType)
        append(',')
        field("policy", payload.policy)
        append(',')
        field("concurrencyKey", payload.concurrencyKey)
        append(',')
        field("outcome", payload.outcome)
        append(",\"attempt\":")
        payload.attempt?.let { append(it) } ?: append("null")
        append(",\"durationMillis\":")
        payload.durationMillis?.let { append(it) } ?: append("null")
        payload.detail?.let {
          append(',')
          field("detail", it)
        }
        append('}')
      }
      is ToolingEventPayload.Diagnostic -> {
        append('{')
        field("type", "diagnostic")
        append(',')
        field("code", payload.code)
        append(',')
        field("message", payload.message)
        payload.source?.let { source ->
          append(",\"source\":{")
          field("path", source.path)
          source.startLine?.let { append(','); field("startLine", it) }
          source.startColumn?.let { append(','); field("startColumn", it) }
          source.endLine?.let { append(','); field("endLine", it) }
          source.endColumn?.let { append(','); field("endColumn", it) }
          append('}')
        }
        append('}')
      }
    }
    append('}')
  }

  private fun StringBuilder.field(name: String, value: String) {
    string(name)
    append(':')
    string(value)
  }

  private fun StringBuilder.field(name: String, value: Number) {
    string(name)
    append(':')
    append(value)
  }

  private fun StringBuilder.string(value: String) {
    append('"')
    value.forEach { char ->
      when (char) {
        '"' -> append("\\\"")
        '\\' -> append("\\\\")
        '\b' -> append("\\b")
        '\u000C' -> append("\\f")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        else -> if (char.code < 0x20) {
          append("\\u")
          append(char.code.toString(16).padStart(4, '0'))
        } else {
          append(char)
        }
      }
    }
    append('"')
  }
}
