# Building Android Apps with Ekam MVI using AI Coding Tools

**Ekam MVI 1.0** is designed to be **LLM-first**. The redesigned implementation is merged into `main` through [PR #58](https://github.com/nagasubscribe-collab/Ekam/pull/58). The stable 1.0.0 release has not yet been published. The previously published 1.0.0 packages are superseded prototypes; build and validate from `main` and consult the production acceptance matrix. Do not copy package coordinates from the historical prototype instructions:
- Every feature lives in **3 predictable files** (`<Name>Contract.kt`, `<Name>Store.kt`, `<Name>Screen.kt`).
- One progressive DSL (ekamStore { on<Intent> { ... } }) covers synchronous transitions, effects, and asynchronous tasks without a public command generic.
- Platform services sit behind EkamPlatform ports, keeping vendor SDKs out of feature modules.
- Optional trace export provides structured diagnostic context; redact sensitive data and obtain approval before external sharing.

This guide shows how to configure and use **Claude Code**, **Antigravity**, **OpenCode**, **VS Code (Copilot / Cline / Roo Code)**, **Cursor**, and **Android Studio (Gemini)** with Ekam MVI.

---

## Instant LLM Context Packs (`llms.txt` & `llms-full.txt`)

Building a **brand-new Android app** that consumes Ekam MVI? You don't have to copy-paste tutorials into your AI chat — Ekam publishes two [`llms.txt`](https://llmstxt.org/)-compliant files live on GitHub Pages:

| Context File | Live URL | Best For |
| :--- | :--- | :--- |
| **Complete Context Pack (`llms-full.txt`)** | `https://nagasubscribe-collab.github.io/Ekam/llms-full.txt` | **Recommended:** Single self-contained file with the canonical 1.0 store DSL, task concurrency/retry rules, child-store ownership, runtime configuration, DI, testing, and anti-patterns. |
| **Compact Doc Index (`llms.txt`)** | `https://nagasubscribe-collab.github.io/Ekam/llms.txt` | Lightweight ~2K-token overview + direct URLs to every tutorial and ADR for browsing agents. |

**Fastest ways to feed it to your AI tool:**
- **Cursor / Windsurf / Cline:** Add `https://nagasubscribe-collab.github.io/Ekam/llms-full.txt` via `@Docs` or reference it directly in chat.
- **Claude Code / OpenCode / Antigravity:** Save once inside your app repo and reference it from `CLAUDE.md` / `AGENTS.md`:
  ```bash
  curl -fsSL https://nagasubscribe-collab.github.io/Ekam/llms-full.txt -o docs/ekam-llms-full.txt
  ```
- **ChatGPT / Gemini Web / Android Studio Gemini:** Paste the `llms-full.txt` URL or upload the file at the start of your prompt.

---

## Quick Setup Matrix (Which File Does Your Tool Auto-Load?)

| AI Tool | Auto-Loaded Config File in This Repo | Status |
| :--- | :--- | :---: |
| **Claude Code** | `CLAUDE.md` (references `AGENTS.md`) | Included at repo root |
| **Google Antigravity** | `AGENTS.md` (or `.agent/rules/ekam-mvi.md`) | Included at repo root |
| **OpenCode** | `AGENTS.md` (with `CLAUDE.md` fallback) | Included at repo root |
| **VS Code — GitHub Copilot** | `.github/copilot-instructions.md` | Included |
| **VS Code — Cline / Roo Code** | `AGENTS.md` (or copy to `.clinerules`) | Ready to use |
| **Cursor** | `AGENTS.md` (or `.cursor/rules/ekam-mvi.mdc` below) | Ready to use |
| **Android Studio — Gemini** | Attach `AGENTS.md` & `docs/llms-full.txt` | Ready to use |

---

## Tool-by-Tool Setup & Best Practices

### 1. Claude Code

Claude Code automatically reads `/CLAUDE.md` at session startup.

**Recommended Workflow:**
1. Open the repo root in your terminal and launch `claude`.
2. Start a task by pointing Claude to the exact feature template:
   > *"Read `docs/llm/FEATURE_PLAYBOOK.md` and `docs/llm/ANTI_PATTERNS.md`. Scaffold a new `:feature:orders` module using `ekam.android.feature` with `OrdersContract.kt`, `OrdersStore.kt`, and `OrdersScreen.kt`. Include a Layer 1 `StoreTestHarness` test and run `./gradlew :feature:orders:testDebugUnitTest`."*
3. Ask Claude to self-verify with Gradle before finishing:
   ```bash
   ./gradlew :ekam-core:test :ekam-platform:testDebugUnitTest :app:testDebugUnitTest
   ```

---

### 2. Google Antigravity

Google Antigravity natively respects `AGENTS.md` at the repository root and supports workspace rules/workflows.

**Optional Workspace Rule (`.agent/rules/ekam-mvi.md`):**
If you are using Ekam inside a **new** consumer repo in Antigravity, add `.agent/rules/ekam-mvi.md` with:

```markdown
---
trigger: always_on
---
Follow `AGENTS.md` and `docs/llm/FEATURE_PLAYBOOK.md` for all Android features.
- Use Ekam's 3-file feature layout (`Contract.kt`, `Store.kt`, `Screen.kt`).
- Keep on<Intent> handlers synchronous; put I/O in runAsync and return typed result intents.
- Choose an explicit task key and ConcurrencyPolicy for every runAsync operation.
- Never import Firebase, LaunchDarkly, Sentry, or OkHttp in `:feature:*` — consume `EkamPlatform` ports.
- Verify changes with `./gradlew :ekam-core:test :ekam-platform:testDebugUnitTest :app:testDebugUnitTest`.
```

**Tip for Antigravity Agentic Runs:** Ask Antigravity to verify both **Layer 1 (`StoreTestHarness`)** and **Layer 2 (`EkamComposeRobot` on Robolectric)** so it catches Compose semantics/UI bugs without needing a physical device.

---

### 3. OpenCode

OpenCode automatically discovers `AGENTS.md` at the project root (and falls back to `CLAUDE.md`).

**Optional `opencode.json` in a consumer repo:**

```json
{
  "$schema": "https://opencode.ai/config.json",
  "instructions": [
    "AGENTS.md",
    "docs/llm/FEATURE_PLAYBOOK.md",
    "docs/llm/ANTI_PATTERNS.md"
  ]
}
```

Then run `opencode` in the repo root and use the prompt templates below.

---

### 4. VS Code (GitHub Copilot, Cline, Roo Code)

- **GitHub Copilot** automatically loads `/.github/copilot-instructions.md` for Copilot Chat and Agent Mode.
- **Cline / Roo Code**: Point your workspace rules to `AGENTS.md` (or reference `@AGENTS.md` and `@docs/llm/FEATURE_PLAYBOOK.md` in your first prompt).
- **Recommended VS Code Extensions**: Kotlin LSP / fwcd Kotlin, Gradle for Java, Markdown Mermaid Preview.

---

### 5. Cursor

Cursor reads `AGENTS.md` automatically. For path-scoped auto-attachment on Kotlin files in a consumer repo, create `.cursor/rules/ekam-mvi.mdc`:

```markdown
---
description: Ekam MVI 1.0 Android architecture rules
globs: ["**/*.kt", "**/build.gradle.kts"]
alwaysApply: true
---
Follow `AGENTS.md` and `docs/llm/FEATURE_PLAYBOOK.md`.
- 3 files per feature: `<Name>Contract.kt`, `<Name>Store.kt`, `<Name>Screen.kt`.
- Use `Loadable<T>` / `PagedState<T>`, explicit `ConcurrencyPolicy`, and `EkamPlatform` ports.
- Write `StoreTestHarness` (Layer 1) and `EkamComposeRobot` (Layer 2) tests.
```

---

### 6. Android Studio (Gemini in Android Studio)

1. Open the repo in Android Studio and open the **Gemini** tool window.
2. Reference `@AGENTS.md` and `@docs/llm/FEATURE_PLAYBOOK.md` when generating new screens.
3. Combine Gemini with **Layer 3 Android Studio Journeys** (`app/src/journeysTest/*.journey.xml`) to generate and run natural-language E2E journeys right on your emulator.

---

## 4 Copy-Paste Prompt Templates (Work in Every AI Tool)

### Prompt 1 — Scaffold a Brand-New Ekam Feature (End-to-End)

```text
Follow AGENTS.md and docs/llm/FEATURE_PLAYBOOK.md strictly.
Create a new feature module `:feature:bookmarks` using `id("ekam.android.feature")`:
1. `BookmarksContract.kt`:
   - State with `query: String`, `items: Loadable<List<Bookmark>>`, and `isSaving: Boolean`
   - Intents for search, toggle bookmark (implementing TrackableIntent), and async results
   - Task blocks using ConcurrencyPolicy.Latest for search and ConcurrencyPolicy.Drop for save
   - One-shot Effect for snackbar notifications
   - Compact `StateSaver` persisting only `query`
2. `BookmarksStore.kt`: create EkamStore<State, Intent, Effect> with ekamStore { on<Intent> { ... } }; use runAsync for repository I/O.
3. `BookmarksScreen.kt`: Jetpack Compose M3 screen using `store.state.collectAsStateWithLifecycle(), and one lifecycle-aware store.effects collector, and snake_case `Modifier.testTag(...)` on all interactive elements.
4. Add a Layer 1 `StoreTestHarness` test proving `Latest` cancellation and `Drop` double-tap protection, plus a Layer 2 `EkamComposeRobot` test.
Run Gradle tests to verify everything compiles and passes.
```

### Prompt 2 — Implement a Custom Vendor Adapter for Any Platform Port

```text
Read docs/tutorials/05-customizing-platform-ports.md and the interface in
`ekam-platform/src/main/kotlin/com/ekam/mvi/platform/EkamConfigAndExperimentsPorts.kt`.
Create a `LaunchDarklyFeatureFlagsAdapter` implementing `EkamFeatureFlags` that:
- Evaluates flags from `LDClient`
- Respects local QA overrides via `overrides: StateFlow<Map<String, Boolean>>`
- Exposes reactive updates through `observeFlag(flag)`
- Includes a unit test verifying override precedence without touching any feature modules.
Wire it cleanly inside `EkamPlatform.build(context) { ... }`.
```

### Prompt 3 — Add an A/B Experiment + Analytics Tracking to an Existing Screen

```text
Using `EkamExperiments` and `TrackableIntent` from `:ekam-platform`:
1. Define a typed `EkamExperiment<PromoBannerVariant>` with variants `Control`, `UrgencyTimer`, and `FreeShipping`.
2. Observe it in the feature store via an `EventSource` using `SubscriptionMode.WhileSubscribed(5_000L)`.
3. Render the variant in Compose with distinct `Modifier.testTag` values.
4. Write a unit test using `DefaultEkamExperiments` + `TestClock` verifying deterministic sticky bucketing, deduplicated `experiment_exposure` analytics, and `forceVariant(...)` QA override.
```

### Prompt 4 — Debug a Runtime Bug Using Ekam's AI Trace JSON

Tap the floating **TRACE** pill in the app → **Copy AI Trace JSON**, then paste into Claude Code / Antigravity / OpenCode / VS Code:

```text
Here is an Ekam MVI runtime trace exported from the Inspector when the bug occurred:
<PASTE AI TRACE JSON HERE>

Inspect the intent sequence, state diffs, and task lifecycle outcomes (CANCELLED / DROPPED / FAILED).
1. Identify the root cause in `<Feature>Store.kt` or `<Feature>Contract.kt`.
2. Write a failing Layer 1 `StoreTestHarness` regression test that reproduces the exact Intent sequence above.
3. Fix the bug cleanly without violating AGENTS.md invariants, and re-run the test suite.
```

---

## Verification Checklist for AI Agents

Before an AI agent marks any Ekam task complete, have it verify:

1. **Zero forbidden imports in `:feature:*`** — No direct Firebase, LaunchDarkly, OkHttp, Sentry, or Room imports inside feature reducers/screens.
2. **Synchronous handlers** — No launch, delay, I/O, or wall-clock access inside on<Intent> handlers.
3. **Explicit task scheduling** — Every runAsync declares a stable key and intentional ConcurrencyPolicy.
4. **Compile-accurate `Loadable`** — Uses `Loadable.Idle`, `Loadable.Loading()` (or `.toLoading()`), `Loadable.Success(...)`, `Loadable.Failure(...)` (or `.toFailure(...)`).
5. **Green Gradle suite**:
   ```bash
   ./gradlew :ekam-core:test :ekam-platform:testDebugUnitTest :app:testDebugUnitTest
   ```
