package com.ekam.mvi.flow

import com.ekam.mvi.core.ToolingEventEnvelope
import com.ekam.mvi.core.ToolingEventKind
import com.ekam.mvi.core.ToolingEventPayload

/**
 * Builds a read-only graph of relationships actually observed in a tooling event stream.
 *
 * This recorder intentionally does not infer unobserved reducer branches. Static-analysis graphs
 * should be merged by a separate analyzer and retain [FlowEdgeEvidence.STATIC_ANALYSIS].
 */
class RuntimeFlowGraphRecorder(
  private val graphId: String,
  private val maxNodes: Int = 500,
) {
  private val nodes = LinkedHashMap<String, FlowNode>()
  private val edges = LinkedHashMap<String, FlowEdge>()
  private val eventNodeIds = HashMap<String, String>()

  init {
    require(graphId.isNotBlank()) { "graphId must not be blank" }
    require(maxNodes > 0) { "maxNodes must be positive" }
  }

  @Synchronized
  fun record(event: ToolingEventEnvelope) {
    when (event.kind) {
      ToolingEventKind.INTENT_RECEIVED -> {
        val payload = event.payload as? ToolingEventPayload.IntentReceived ?: return
        val nodeId = "intent:${event.eventId}"
        putNode(FlowNode(
          id = nodeId,
          label = payload.summary,
          kind = FlowNodeKind.INTENT,
          metadata = mapOf("intentType" to payload.intentType, "storeId" to event.storeId),
        ))
        eventNodeIds[event.eventId] = nodeId
      }

      ToolingEventKind.TRANSITION_COMMITTED -> {
        val payload = event.payload as? ToolingEventPayload.TransitionCommitted ?: return
        val nodeId = "transition:${event.eventId}"
        putNode(FlowNode(
          id = nodeId,
          label = payload.intentSummary,
          kind = FlowNodeKind.STATE,
          metadata = mapOf(
            "changedFields" to payload.changedFields.joinToString(","),
            "reducerDurationMicros" to payload.reducerDurationMicros.toString(),
            "storeId" to event.storeId,
          ),
        ))
        eventNodeIds[event.eventId] = nodeId
        event.correlationId
          ?.let(eventNodeIds::get)
          ?.let { intentNodeId ->
            addRuntimeEdge(intentNodeId, nodeId, "reduced into state")
            eventNodeIds.remove(event.correlationId)
          }
      }

      ToolingEventKind.COMMAND_SCHEDULED,
      ToolingEventKind.COMMAND_STARTED,
      ToolingEventKind.COMMAND_CANCELLED,
      ToolingEventKind.COMMAND_DROPPED,
      ToolingEventKind.COMMAND_RETRIED,
      ToolingEventKind.COMMAND_COMPLETED,
      ToolingEventKind.COMMAND_FAILED -> {
        val payload = event.payload as? ToolingEventPayload.CommandLifecycle ?: return
        val nodeId = "command:${payload.commandId}"
        val previous = nodes[nodeId]
        putNode(FlowNode(
          id = nodeId,
          label = "${payload.commandType} [${payload.policy}]",
          kind = FlowNodeKind.COMMAND,
          metadata = (previous?.metadata.orEmpty() + mapOf(
            "commandId" to payload.commandId,
            "outcome" to payload.outcome,
            "attempt" to (payload.attempt?.toString() ?: ""),
            "durationMillis" to (payload.durationMillis?.toString() ?: ""),
            "concurrencyKey" to payload.concurrencyKey,
            "storeId" to event.storeId,
          )).filterValues { it.isNotEmpty() },
        ))
        if (event.kind == ToolingEventKind.COMMAND_SCHEDULED) {
          event.correlationId
            ?.let(eventNodeIds::get)
            ?.let { transitionNodeId ->
              addRuntimeEdge(transitionNodeId, nodeId, "schedules command")
              eventNodeIds.remove(event.correlationId)
            }
        }
      }

      else -> Unit
    }
  }

  @Synchronized
  fun snapshot(): FlowGraph = FlowGraph(
    graphId = graphId,
    nodes = nodes.values.toList(),
    edges = edges.values.toList(),
  )

  private fun putNode(node: FlowNode) {
    nodes[node.id] = node
    while (nodes.size > maxNodes) {
      val evictedId = nodes.keys.first()
      nodes.remove(evictedId)
      edges.entries.removeAll { (_, edge) -> edge.fromId == evictedId || edge.toId == evictedId }
      eventNodeIds.entries.removeAll { (_, nodeId) -> nodeId == evictedId }
    }
  }

  private fun addRuntimeEdge(fromId: String, toId: String, relationship: String) {
    val key = "$fromId|$toId|$relationship"
    edges.putIfAbsent(
      key,
      FlowEdge(
        fromId = fromId,
        toId = toId,
        relationship = relationship,
        evidence = FlowEdgeEvidence.RUNTIME_OBSERVED,
      ),
    )
  }
}
