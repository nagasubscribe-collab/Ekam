---
name: ekam-architecture-review
description: Critically review Ekam public API, runtime semantics, extensibility, performance, compatibility, platform boundaries, and production readiness.
---

# Ekam architecture review

Use this skill before stabilizing public APIs, adding framework modules, changing runtime behavior, or declaring a release production-ready.

## Review dimensions

### API simplicity and power
- Can a newcomer implement a simple store without learning advanced runtime concepts?
- Can advanced features be added without switching to a different authoring model?
- Are types inferred naturally? Are overloads safe under JVM erasure?
- Are names, defaults, and failure modes obvious?
- Are extension points typed, narrow, documented, and independently testable?

### Runtime correctness
- Are state transitions serialized and atomic?
- Is reducer execution synchronous and pure?
- Are task scheduling, identity, cancellation, result routing, retry, and shutdown semantics explicit?
- Are buffers bounded and overflow behavior documented?
- Are synchronous observer callback exceptions (including CancellationException) isolated from the actor, while cancellation from suspending work still propagates? Are fatal JVM errors allowed to surface?
- Are parent/child ownership and close races safe and idempotent?
- Are persistence restore barriers, schema evolution, and corruption behavior specified?

### Extensibility and boundaries
- Is core independent of Android and UI frameworks?
- Are platform capabilities expressed as ports with adapters outside core?
- Can consumers add runtime events and observers without exhaustive sealed-type coupling?
- Is the tooling wire protocol versioned independently from in-memory runtime events?
- Can DI, testing, Studio, and AI integrations be optional rather than mandatory dependencies?

### Production quality
- Review thread safety, memory/resource bounds, lifecycle leaks, dispatcher starvation, and performance.
- Require deterministic tests for race conditions and failure paths.
- Verify binary/API surface, dependency graph, Android minimum/target SDK, and publication metadata.
- Validate with an external consumer sample, not only tests inside the framework repository.
- Check docs, examples, and generated context packs against the compiled public API.

## AI/LLM friendliness

- Provide short canonical examples for common tasks and advanced recipes for uncommon ones.
- Publish versioned skills and context packs that point to source declarations and ADRs.
- Make diagnostics structured and causally correlated, with privacy-safe redaction.
- Add prompt/retrieval evaluations for fabricated API symbols, outdated examples, incorrect cancellation claims, and missing tests.
- Require compilation and test execution before AI-generated changes can be labelled validated.
- Do not embed an LLM provider in core or require network access for ordinary framework use.

## Verdict format

For every finding, state severity, concrete evidence, user impact, and a recommended fix. Distinguish release blockers from improvements. Do not call the framework production-ready while critical semantics are untested or consumer examples still target a previous API.
