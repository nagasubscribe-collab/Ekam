# Ekam Studio Desktop

The standalone Studio client is a local-only Compose Desktop application in `:studio:desktop`.

## Included

- Live event timeline, observed-store selector, command monitor, case-insensitive search, independent event-kind filtering, and filtered NDJSON copy.
- Reconnection with up to five retries and bounded exponential backoff; manual disconnect cancels retries.
- Structured event inspection, event/correlation IDs, related intent/transition/command events, transition and command summaries.
- Bounded allowlisted state snapshots, historical inspection, and field-level comparison.

## Requirements

- JDK 21 and Gradle 9.3.1 (the repository wrapper is recommended).
- Android SDK is not required to run Studio itself.
- A host app that explicitly emits tooling frames is required for meaningful data.

## Run from source

From the repository root:

```bash
./gradlew :studio:desktop:run
```

On Windows use `gradlew.bat :studio:desktop:run`.

Build a native installer for the current operating system:

```bash
./gradlew :studio:desktop:packageDistributionForCurrentOS
```

Installers are written under `studio/desktop/build/compose/binaries/main/`.

## Connect a host application

Studio is a viewer; launching it alone does not create events. The host must start a `LoopbackToolingServer`, route its store observer events to that server, and expose the actual bound port.

1. In a debug-only host setup, create and start the server:

   ```kotlin
   @OptIn(EkamExperimentalApi::class)
   val studioServer = LoopbackToolingServer(requestedPort = 0).start()
   Log.i("EkamStudio", "Studio listening on 127.0.0.1:${studioServer.port}")
   ```

   Port `0` asks the OS for an available port. Read `port` only after `start()`. The listener binds exclusively to loopback; it is not reachable from another device or over the LAN.

2. Construct an `EkamToolingObserver` with a `ToolingSession` and the started server as its `ToolingEventSink`. Attach it at the host's existing `StoreObserver` registration point for each store to inspect. The server also implements `ToolingSnapshotSink`.

3. Keep the server alive for the debug session and call `studioServer.close()` when the host session shuts down. Do not create it from a composable or on every screen navigation.

4. Launch Studio and enter the logged port in its connection field.

The showcase app currently has an embedded Inspector tab and trace pill. Those are distinct from the standalone desktop client. The desktop client remains empty until the host explicitly wires the loopback server and observer.

### Optional state snapshots

To populate the State Inspector, attach a `ToolingSnapshotObserver` for selected stores. Supply a stable session ID, schema version, non-empty field allowlist, and host-owned `ToolingSnapshotProvider` that converts approved values to strings. Pass the same server as the `ToolingSnapshotSink`.

Only allowlisted scalar strings cross the process boundary. Mask sensitive fields with `redactedFields` or a redactor. Never expose credentials, tokens, personal data, or arbitrary state object graphs. See [State Snapshot Bridge](STATE_SNAPSHOT_BRIDGE.md) and [Read-only Time Travel](READ_ONLY_TIME_TRAVEL.md).

## Build and install the demo apps

```bash
./gradlew :app:assembleDebug
./gradlew -p samples/todo-app assembleDebug
```

APK locations:

- `app/build/outputs/apk/debug/` — Ekam Showcase (RoastOps, Lab, embedded Inspector, ADRs).
- `samples/todo-app/app/build/outputs/apk/debug/` — standalone Todo sample.

The **Build Demo Artifacts** workflow builds both APKs for relevant pull requests and pushes to `main`. Download `ekam-android-demo-apks` from the run's Artifacts section. These are debug/demo APKs, retained for 14 days, not Play Store releases.

## Release downloads

Pushing a version tag such as `v1.0.1` triggers a release build. The workflow attaches the showcase and Todo demo APKs plus native Studio installers for Linux (.deb), Windows (.msi), and macOS (.dmg) to the GitHub Release.

The Android APKs are debug builds. Studio installers are currently unsigned, and macOS packages are not notarized. Production Android distribution needs a separate protected signing configuration; desktop signing/notarization can be added when release identity and credentials are available.

## Deliberate limitations

- Studio connects only to loopback; it does not discover devices or connect over a LAN.
- Snapshot history is in-memory only and is not persisted across reconnects or process restarts.
- Time travel is inspection-only: no restore, replay, reducer invocation, command dispatch, or live-state mutation.
- Source navigation, persistent trace bundles, Flow graph rendering, AI-assisted diagnosis, and an Android Studio plugin remain future extensions.
