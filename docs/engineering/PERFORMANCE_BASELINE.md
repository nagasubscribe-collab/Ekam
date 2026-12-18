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

Five-round CI sample on exact PR candidate `5f4bab7c15505126d749a78a0040094e4235f19e` (performance job in run `50265766003`):

| Scenario | Median transitions/s | Min–max transitions/s | p50 / p95 / p99 batch latency |
|---|---:|---:|---:|
| Sequential | 1,335,651 | 438,651–1,366,894 | 0.723 / 1.745 / 6.087 µs |
| Four producers | 1,495,000 | 638,211–1,539,024 | — |
| Lightweight observer | 606,871 | 494,830–631,928 | 1.612 / 2.486 / 2.922 µs |
| Full-trace observer | 113,346 | 107,958–123,290 | 6.941 / 16.929 / 17.858 µs |

Environment: Temurin JDK 21.0.13.1, Linux amd64, 4 reported processors; 100,000 warm-up and 100,000 measured transitions per round, five rounds, batches of 100. The first round remains more affected by JIT compilation, so compare medians and ranges rather than a single round.

Observer counts: lightweight observer delivered 492,549 callbacks and dropped 14,892 diagnostic notifications; full-trace observer delivered all 500,000 callbacks with no drops. These counts are diagnostics, not state-transition loss.
