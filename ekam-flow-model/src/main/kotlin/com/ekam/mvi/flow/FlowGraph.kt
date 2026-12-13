package com.ekam.mvi.flow

enum class FlowNodeKind {
  STORE, INTENT, REDUCER, STATE, COMMAND, EFFECT, EFFECT_HANDLER, EVENT_SOURCE,
}

enum class FlowEdgeEvidence {
  STATIC_ANALYSIS, RUNTIME_OBSERVED, DEVELOPER_DECLARED,
}

data class FlowSourceLocation(
  val path: String,
  val startLine: Int? = null,
  val startColumn: Int? = null,
  val endLine: Int? = null,
  val endColumn: Int? = null,
) {
  init {
    require(path.isNotBlank()) { "path must not be blank" }
    require(startLine == null || startLine > 0) { "startLine must be positive" }
    require(startColumn == null || startColumn > 0) { "startColumn must be positive" }
    require(endLine == null || endLine > 0) { "endLine must be positive" }
    require(endColumn == null || endColumn > 0) { "endColumn must be positive" }
  }
}

data class FlowNode(
  val id: String,
  val label: String,
  val kind: FlowNodeKind,
  val source: FlowSourceLocation? = null,
  val metadata: Map<String, String> = emptyMap(),
) {
  init {
    require(id.isNotBlank()) { "node id must not be blank" }
    require(label.isNotBlank()) { "node label must not be blank" }
  }
}

data class FlowEdge(
  val fromId: String,
  val toId: String,
  val relationship: String,
  val evidence: FlowEdgeEvidence = FlowEdgeEvidence.STATIC_ANALYSIS,
  val metadata: Map<String, String> = emptyMap(),
) {
  init {
    require(fromId.isNotBlank()) { "fromId must not be blank" }
    require(toId.isNotBlank()) { "toId must not be blank" }
    require(relationship.isNotBlank()) { "relationship must not be blank" }
  }
}

/**
 * Immutable graph for one feature or store. Cycles are valid because state-driven flows are
 * naturally cyclic. Static possibilities and runtime observations retain separate provenance.
 */
class FlowGraph(
  val graphId: String,
  nodes: List<FlowNode>,
  edges: List<FlowEdge>,
) {
  val nodes: List<FlowNode> = nodes.toList()
  val edges: List<FlowEdge> = edges.toList()
  private val nodeIndex: Map<String, FlowNode>

  init {
    require(graphId.isNotBlank()) { "graphId must not be blank" }
    require(this.nodes.map { it.id }.distinct().size == this.nodes.size) {
      "node ids must be unique within a graph"
    }
    nodeIndex = this.nodes.associateBy { it.id }
    this.edges.forEach { edge ->
      require(edge.fromId in nodeIndex) { "edge source '${edge.fromId}' does not exist" }
      require(edge.toId in nodeIndex) { "edge target '${edge.toId}' does not exist" }
    }
  }

  fun node(id: String): FlowNode? = nodeIndex[id]
  fun outgoing(nodeId: String): List<FlowEdge> = edges.filter { it.fromId == nodeId }
  fun incoming(nodeId: String): List<FlowEdge> = edges.filter { it.toId == nodeId }
}

class FlowGraphBuilder(private val graphId: String) {
  private val nodes = LinkedHashMap<String, FlowNode>()
  private val edges = mutableListOf<FlowEdge>()

  fun addNode(node: FlowNode): FlowGraphBuilder = apply {
    require(nodes.putIfAbsent(node.id, node) == null) {
      "duplicate node id '${node.id}'"
    }
  }

  fun addEdge(edge: FlowEdge): FlowGraphBuilder = apply {
    edges += edge
  }

  fun build(): FlowGraph = FlowGraph(
    graphId = graphId,
    nodes = nodes.values.toList(),
    edges = edges.toList(),
  )
}
