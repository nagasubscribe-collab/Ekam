# Ekam runtime performance baseline

The repository includes a repeatable actor-throughput harness in `:verification:performance`. It measures the public `send()` path rather than calling internal actor methods.

## Run

From the repository root:

```bash
./gradlew :verification:performance:run
```

The harness:
- warms up each scenario with 100,000 transitions;
- runs five measured rounds of 100,000 committed transitions sequentially and with four concurrent producers;
- compares no observers, a lightweight `onTransitionCommitted` observer, and an opt-in full-trace observer;
- reports median/minimum/maximum throughput across rounds and p50/p95/p99 per-transition batch latency;
- reports observer callback and dropped-notification counts;
- verifies the final state count so a fast run cannot hide dropped or duplicated state transitions;
- prints JVM, OS, architecture, and available processor count for reproducibility.

## Interpretation

The full-trace observer opts into `requiresTransitionTrace`; ordinary observers do not cause `TraceEntry`, state-summary, or structural-diff allocation. This is a lightweight regression baseline, not a JMH microbenchmark. Run it on an otherwise idle, documented machine with the same JDK and power profile when comparing revisions. Compare medians and ranges, not one sample. The CI runner is shared and its timing is not an SLA.

The bounded observer queue intentionally reports dropped diagnostic notifications under saturation. These drops do not represent state-transition loss; the state actor remains acknowledged and ordered. A high drop count is useful evidence of observer backpressure and should be considered when enabling expensive observers.

No numeric pass/fail threshold is configured. The five-round output is retained as a repeatable reference distribution; a hardware-independent throughput SLA would be misleading. Functional correctness remains gated by deterministic actor, lifecycle, soak, and consumer tests.

## Latest recorded CI sample

Five-round CI sample on commit `4a4a7ce668e5b3875be377a8893d764494a67570` (performance job in run `50263565927`):

| Scenario | Median transitions/s | Min–max transitions/s | p50 / p95 / p99 batch latency |
|---|---:|---:|---:|
| Sequential | 1,503,451 | 447,574–1,541,984 | 0.648 / 2.125 / 5.667 µs |
| Four producers | 1,719,816 | 846,068–1,852,031 | — |
| Lightweight observer | 705,154 | 539,818–721,409 | 1.389 / 2.640 / 2.964 µs |
| Full-trace observer | 145,940 | 142,274–175,247 | 5.823 / 13.541 / 15.247 µs |

Environment: Temurin JDK 21.0.13.1, Linux amd64, 4 reported processors; 100,000 warm-up and 100,000 measured transitions per round, five rounds, batches of 100. The first round remains more affected by JIT compilation, so compare medians and ranges rather than a single round.

Observer counts: lightweight observer delivered 492,895 callbacks and dropped 14,199 diagnostic notifications; full-trace observer delivered all 500,000 callbacks with no drops. These counts are diagnostics, not state-transition loss.
