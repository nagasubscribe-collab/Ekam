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

The most recent five-round sample before increasing warm-up to 100,000 operations was collected on commit `451493003aff9a4d235b642cdc0debd07d22dfe6` (run `50258735469`):

| Scenario | Median transitions/s | Min–max transitions/s | p50 / p95 / p99 batch latency |
|---|---:|---:|---:|
| Sequential | 1,351,637 | 484,440–1,724,152 | 0.718 / 2.447 / 3.387 µs |
| Four producers | 1,968,002 | 929,866–2,040,403 | — |
| Lightweight observer | 782,639 | 359,475–819,521 | 1.235 / 2.497 / 10.987 µs |
| Full-trace observer | 116,830 | 94,638–132,775 | 7.131 / 12.773 / 15.623 µs |

Environment: Temurin JDK 21.0.13.1, Linux amd64, 4 reported processors; 10,000 warm-up and 100,000 measured transitions per round, five rounds, batches of 100. The first round is materially slower due to JIT warm-up, which is why the harness now uses 100,000 warm-up transitions. The next candidate run will replace this pre-adjustment sample with the current warm-up setting.

Observer counts in that run: lightweight observer delivered 455,705 callbacks and dropped 88,561 diagnostic notifications; full-trace observer delivered 499,462 callbacks and dropped 1,618. These counts are diagnostics, not state-transition loss.
