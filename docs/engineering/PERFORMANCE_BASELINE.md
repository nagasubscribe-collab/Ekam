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

## First CI sample (not a release threshold)

The first automated sample was collected on commit `5454d14a937740405c83aaa8bb54bd35533ad1e4` using the GitHub-hosted Linux runner:

- Environment: Temurin JDK 21.0.13.1, Linux amd64, 4 reported processors.
- Workload: 10,000 warm-up transitions and 100,000 measured transitions per scenario; latency batches contain 100 sends.
- Sequential: 538,194 transitions/s; batch-derived p50/p95/p99 latency 1.281/3.796/7.023 µs.
- Four concurrent producers: 831,526 transitions/s.
- Lightweight observer: 272,846 transitions/s; p50/p95/p99 2.231/14.043/18.869 µs; 72,788 callbacks and 54,408 dropped observer notifications.
- Full-trace observer: 102,227 transitions/s; p50/p95/p99 10.100/17.397/18.947 µs; 99,019 callbacks and 2,958 dropped observer notifications.

This is one shared-runner sample only. It establishes that the harness executes and provides an initial comparison; it is not a stable reference distribution, an SLA, or a pass/fail threshold. Repeat the run on a controlled runner before drawing performance conclusions. Observer drops are counted and exposed by the runtime's bounded diagnostic queue; they are not state-transition loss.
