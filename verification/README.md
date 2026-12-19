# Verification

The `verification/` directory contains checks that validate Ekam from outside the framework's own module tests. These projects and scripts are development/CI infrastructure: application developers do **not** add this directory or its contents as runtime dependencies.

The checks answer different questions:

- Does the published artifact graph work for an independent consumer?
- Can an Android application consume the Android artifacts and discover the shipped custom Lint rule?
- Do the Kotlin examples in the documentation still compile against the current source?
- Are important architectural boundaries enforced?
- What does a small runtime performance measurement report?
- Do coding agents understand the current API and its important semantics?

## Contents

| Path | What it verifies | How it is run |
|---|---|---|
| `consumer-smoke/` | Independent JVM consumer resolving Ekam artifacts and the BOM, rather than depending on source projects. | CI runs a clean build after publishing the candidate artifacts to Maven Local. |
| `android-consumer-smoke/` | Independent Android app consumption: Kotlin compilation, Android Lint, release assembly, unit tests, and detection of the published Ekam Lint issue. | CI runs the consumer tasks after publishing candidate artifacts to Maven Local. |
| `docs-snippets/` | Compilability of Kotlin examples maintained for documentation. | Root Gradle project, `:verification:docs-snippets:compileKotlin`; Detekt also runs in CI. |
| `performance/` | A small executable measurement of runtime actor throughput and observer overhead. | Root Gradle project, `:verification:performance:run`. |
| `llm-regression/` | Manual prompt fixtures for evaluating whether coding agents use real Ekam APIs and preserve runtime, ownership, and privacy semantics. | Human-run evaluation; it is not an automated model benchmark. |
| `verify-core-boundary.sh` | Guards against reintroducing superseded core APIs or making core depend on optional tooling. | `bash verification/verify-core-boundary.sh` and CI. |

## Run checks locally

Run commands from the repository root unless a command explicitly uses `-p`.

### Architecture boundary

```bash
bash verification/verify-core-boundary.sh
```

This is a fast source/build-file guard. It complements, but does not replace, compilation and tests.

### Documentation snippets

```bash
./gradlew :verification:docs-snippets:compileKotlin
./gradlew :verification:docs-snippets:detekt
```

When changing a public API or a documented example, run these checks so examples do not silently drift from the implementation.

### Performance measurement

```bash
./gradlew :verification:performance:run
```

This runs the checked-in measurement program. Treat its output as diagnostic/comparative data, not as a universal performance guarantee. Results depend on the machine, JVM, warm-up, and execution environment. Compare runs under similar conditions; do not infer a regression from a single noisy run. The current CI job executes the measurement but does not establish a published cross-machine performance SLA.

### Independent JVM consumer

The consumer smoke project is a separate Gradle build and resolves the Ekam coordinates declared in its own build file. CI first publishes the candidate modules and BOM to the local Maven repository, then builds the consumer.

To reproduce that flow locally:

```bash
./gradlew \
  :ekam-core:publishToMavenLocal \
  :ekam-bom:publishToMavenLocal \
  :ekam-ai-api:publishToMavenLocal \
  :ekam-flow-model:publishToMavenLocal \
  :ekam-tooling:publishToMavenLocal
./gradlew -p verification/consumer-smoke clean build
```

The consumer build also uses the Ekam convention plugin published by CI from `build-logic`. If reproducing the full CI job, publish that plugin first:

```bash
./gradlew -p build-logic :convention:publishToMavenLocal
```

Use the same version coordinates expected by the smoke project's build file when changing its fixture.

### Independent Android consumer

The Android consumer is likewise a separate Gradle build. It checks more than whether the app compiles: its Lint report must contain the expected Ekam rule, proving that the consumer can discover the rule packaged with the Android artifact.

The CI flow publishes the Android/framework artifacts to Maven Local, then runs:

```bash
./gradlew -p verification/android-consumer-smoke \
  :app:compileDebugKotlin \
  :app:lintDebug \
  :app:assembleRelease \
  :app:testDebugUnitTest
```

The local machine needs a compatible JDK, Android SDK, and the Android SDK platforms/build-tools required by the sample. For an exact reproduction, follow the Android setup and artifact-publishing steps in `.github/workflows/ci.yml`.

## What runs in CI?

The repository's `.github/workflows/ci.yml` is the source of truth for the current automation. At the time of writing, the verification-related checks are:

| CI job / step | Verification coverage |
|---|---|
| Core and JVM modules | Compiles documentation snippets; runs JVM module tests and ABI checks. |
| Android platform and integrations | Publishes candidate artifacts to Maven Local, builds the independent JVM consumer, and builds/tests/lints the independent Android consumer. |
| Architecture boundaries | Runs `verify-core-boundary.sh` and Detekt, including the documentation-snippets module. |
| Runtime performance baseline | Runs `:verification:performance:run`. |
| Dependency integrity | Re-runs selected verification-related builds with strict dependency verification and checks required lock/verification metadata. |
| CI summary | Requires the listed validation jobs to succeed. |

The standalone consumer checks validate the artifact experience rather than only project-to-project dependencies. This matters because source-set tests alone can miss publication metadata, transitive dependency, packaging, or Lint-discovery problems.

CI configuration evolves. If this table and the workflow ever differ, the workflow is authoritative; update this README in the same change that alters the verification jobs.

## Manual LLM regression evaluation

The `llm-regression/` directory contains repeatable prompts and scoring expectations for coding agents. Read its [evaluation guide](llm-regression/README.md) before running a session.

These fixtures are **not automatically executed by CI**, and the presence of a prompt is not evidence that a model passed it. For every evaluated case, record at least:

- Agent/model and version.
- Evaluation date and exact repository commit SHA.
- Prompt/case and raw response.
- PASS or FAIL, with reviewer rationale.
- Incorrect or invented APIs, semantic/privacy violations, and missing tests.

Run each case in a clean agent session against the exact revision being evaluated. Judge the implementation against the code at that revision, not against plausible-sounding explanations. Do not publish aggregate pass claims unless the underlying evaluation records exist and are reviewable.

## Interpreting results

- **Consumer smoke failure:** investigate publication coordinates, POM/transitive dependencies, Gradle plugin resolution, Android packaging, or consumer-facing API compatibility. Do not immediately work around it by adding project dependencies to the smoke app; that would defeat the test.
- **Documentation snippet failure:** update the example to the current public API, or fix the implementation if the documented API is intended and supported.
- **Boundary script failure:** inspect the reported source/build-file match and decide whether it is a genuine architecture regression. Change the guard only when the architecture itself has intentionally changed.
- **Performance output:** compare like-for-like runs and inspect variance before changing runtime code. The measurement is not a substitute for a dedicated benchmark suite or a stable performance budget.
- **LLM fixture failure:** preserve the exact prompt, model/version, repository SHA, and response. Determine whether the fixture is stale or the agent misunderstood current behavior before changing framework documentation or APIs.

## When to update this directory

Update the relevant verification assets whenever a change affects:

- Published coordinates, BOM contents, Gradle plugin publication, transitive dependencies, or Android AAR packaging.
- Public APIs or examples shown in documentation.
- Core/tooling dependency boundaries or other enforced architecture rules.
- Runtime hot paths whose performance characteristics are important.
- Ekam API semantics, concurrency, child ownership, persistence, or AI privacy boundaries covered by the LLM fixtures.

Keep checks independent and focused: each should fail for a clear reason and provide enough output to diagnose the problem.
