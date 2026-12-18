# Ekam runtime performance baseline

The repository includes a repeatable actor-throughput harness in `:verification:performance`. It measures the public `send()` path rather than calling internal actor methods.

## Run

From the repository root:

```bash
./gradlew :verification:performance:run
```

The harness:
- warms up each scenario before measurement;
- measures 100,000 committed transitions sequentially and with four concurrent producers;
- compares no observers, a lightweight `onTransitionCommitted` observer, and an opt-in full-trace observer to quantify the cost of state snapshots and structural diffs;
- reports throughput and p50/p95/p99 per-transition latency derived from fixed-size batches, plus observer callback/drop counts;
- verifies the final state count so a fast run cannot hide dropped or duplicated transitions;
- prints JVM, OS, architecture, and available processor count for reproducibility.

## Interpretation

The full-trace observer opts into `requiresTransitionTrace`; ordinary observers do not cause `TraceEntry`, state-summary, or structural-diff allocation. This is a lightweight regression baseline, not a JMH microbenchmark. Run it on an otherwise idle, documented machine with the same JDK and power profile when comparing revisions. Repeat at least five times and compare medians; do not use one run as a release claim. Record the commit SHA and environment with every result.

No numeric pass/fail threshold is configured yet. Establish a reference distribution from repeated runs on the release CI runner before setting a threshold; avoid inventing a threshold from an uncontrolled developer machine. Functional correctness remains gated by the deterministic actor and lifecycle tests, not by this benchmark.
