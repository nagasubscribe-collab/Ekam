# Ekam Fundamentals — Start Here

This short learning path teaches the essential ideas behind Ekam before asking you to build a complete feature. It assumes only basic Kotlin knowledge. You do not need prior MVI experience.

## What you will learn

By the end, you should be able to explain the Ekam event loop, design immutable state, write a pure reducer, move asynchronous work into a command handler, and connect a Store to Jetpack Compose safely.

## Learning path

1. [The Ekam mental model](01-mental-model.md) — MVI, unidirectional data flow, the Store, and the role of each building block.
2. [State, Intent, Reducer, and Transition](02-state-intent-reducer.md) — Model a screen and calculate the next state without side effects.
3. [Commands, EffectHandlers, and Effects](03-commands-and-effects.md) — Perform asynchronous work, report results, handle concurrency, and distinguish persistent UI state from one-shot events.
4. [Compose, ViewModel, and lifecycle](04-compose-and-lifecycle.md) — Collect state, dispatch intents, handle effects, and understand ownership and cleanup.

After these lessons, continue with [Getting Started](../getting-started.md) and [Tutorial 1: Build Your First Feature](../tutorials/01-first-feature.md).

## The learning stages

- **Fundamentals:** Understand the model and build a mental map.
- **Build features:** Apply the model to real screens, network requests, forms, and lists.
- **Production engineering:** Learn concurrency, process-death recovery, testing, platform ports, DI, Studio, and static analysis.

The [Core Concepts guide](../core-concepts.md) remains a concise reference. This Fundamentals path is more tutorial-oriented and introduces each concept in a deliberate order.
