# Getting Started

> **Release status:** The redesigned Ekam 1.0 implementation is merged into `main`, but the stable 1.0.0 packages have not yet been published. The previously published 1.0.0 artifacts are superseded prototype packages and must not be used as the current API.

This page is retained as the historical entry point for older documentation links. Follow the canonical, current guide instead:

- **[Ekam 1.0 — Getting Started](ekam-1.0.md)** — current store API, setup, and examples.
- [Core concepts](core-concepts.md) — beginner-friendly explanation of stores, state, intents, and effects.
- [Tutorial 1: Build your first feature](tutorials/01-first-feature.md) — step-by-step feature implementation.
- [Build, versioning, and publishing](tutorials/06-gradle-bom-and-publishing.md) — source builds and release process.

## Important: package availability

Do not follow archived snippets that resolve `com.ekam.mvi` version `1.0.0` from GitHub Packages as if they were the redesigned release. The stable 1.0.0 publication has not happened. Until it is announced, build and validate from the repository's `main` branch:

```bash
git clone https://github.com/nagasubscribe-collab/Ekam.git
cd Ekam
git checkout main
./gradlew :ekam-core:test
```

See the [production acceptance matrix](architecture/EKAM_1_0_ACCEPTANCE_MATRIX.md) for release evidence and outstanding gates.
