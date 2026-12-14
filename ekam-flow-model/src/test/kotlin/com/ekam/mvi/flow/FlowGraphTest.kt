package com.ekam.mvi.flow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowGraphTest {
  @Test
  fun `builder creates graph and supports incoming and outgoing traversal`() {
    val graph = FlowGraphBuilder("product-search")
      .addNode(FlowNode("intent.query", "QueryChanged", FlowNodeKind.INTENT))
      .addNode(FlowNode("reducer", "SearchReducer", FlowNodeKind.REDUCER))
      .addNode(FlowNode("state.loading", "Loading", FlowNodeKind.STATE))
      .addEdge(FlowEdge("intent.query", "reducer", "handled by"))
      .addEdge(FlowEdge("reducer", "state.loading", "produces"))
      .build()

    assertEquals("product-search", graph.graphId)
    assertEquals(3, graph.nodes.size)
    assertEquals(1, graph.outgoing("intent.query").size)
    assertEquals(1, graph.incoming("state.loading").size)
    assertEquals("SearchReducer", graph.node("reducer")?.label)
    assertNull(graph.node("missing"))
  }

  @Test
  fun `graph allows cycles and distinguishes static from runtime evidence`() {
    val graph = FlowGraph(
      graphId = "counter",
      nodes = listOf(
        FlowNode("intent", "Increment", FlowNodeKind.INTENT),
        FlowNode("reducer", "Reducer", FlowNodeKind.REDUCER),
        FlowNode("state", "CounterState", FlowNodeKind.STATE),
      ),
      edges = listOf(
        FlowEdge("intent", "reducer", "handled by", FlowEdgeEvidence.STATIC_ANALYSIS),
        FlowEdge("reducer", "state", "produces", FlowEdgeEvidence.STATIC_ANALYSIS),
        FlowEdge("state", "intent", "next interaction", FlowEdgeEvidence.RUNTIME_OBSERVED),
      ),
    )

    assertEquals(3, graph.edges.size)
    assertTrue(graph.edges.any { it.evidence == FlowEdgeEvidence.RUNTIME_OBSERVED })
    assertTrue(graph.edges.any { it.evidence == FlowEdgeEvidence.STATIC_ANALYSIS })
  }

  @Test
  fun `builder rejects duplicate nodes and graph rejects dangling edges`() {
    val builder = FlowGraphBuilder("invalid")
      .addNode(FlowNode("store", "Store", FlowNodeKind.STORE))

    assertThrows(IllegalArgumentException::class.java) {
      builder.addNode(FlowNode("store", "Another Store", FlowNodeKind.STORE))
    }
    assertThrows(IllegalArgumentException::class.java) {
      FlowGraph(
        graphId = "dangling",
        nodes = listOf(FlowNode("store", "Store", FlowNodeKind.STORE)),
        edges = listOf(FlowEdge("store", "missing", "connects")),
      )
    }
  }

  @Test
  fun `source locations validate positive coordinates`() {
    assertThrows(IllegalArgumentException::class.java) {
      FlowSourceLocation("src/Search.kt", startLine = 0)
    }
    val source = FlowSourceLocation("src/Search.kt", startLine = 12, startColumn = 4)
    assertEquals(12, source.startLine)
    assertFalse(source.path.isBlank())
  }
}
