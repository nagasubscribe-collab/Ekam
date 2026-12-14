# Ekam Studio Desktop MVP

The first standalone Studio slice is a local-only Compose Desktop application in `:studio:desktop`.

## Included

- Connect to an explicitly started Ekam loopback tooling server by port.
- Display a bounded live event timeline.
- Derive a store explorer from observed `storeId` values.
- Filter the command monitor to command lifecycle event kinds.
- Copy visible events as newline-delimited JSON for sharing or local analysis.
- Disconnect the stream when the application window closes.

## Deliberate limitations

- The app connects only to the local loopback interface; it does not discover devices or connect over a LAN.
- The v1 protocol contains summaries, not arbitrary state snapshots. The State Inspector panel explains this boundary rather than reconstructing state from summaries.
- Read-only time travel, structured snapshot transfer, source navigation, Flow graph rendering, and AI-assisted diagnosis are follow-up slices.
- The desktop client is a passive observer. It cannot send intents, execute commands, or modify the running application.

## Run

From the repository root:

```bash
./gradlew :studio:desktop:run
```

Start the host application's opt-in `LoopbackToolingServer`, then enter its selected port in Studio.
The server's port is chosen by the host; when using port `0`, read the actual bound port from
`LoopbackToolingServer.port` and surface it in the host's debug UI or logs.
