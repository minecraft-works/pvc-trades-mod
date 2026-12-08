# AGENTS.md

Guide for AI agents (and humans) working on this mod. Keep it accurate: when
you change a convention, a command or the structure, update this file.

## Project

Client-only Fabric mod (Minecraft 1.21.11, Mojang mappings, Loom
`net.fabricmc.fabric-loom-remap`) that shows the PVC Trades route from the
web app's device sync. The contract is the web repository's
`docs/sync-protocol.md` (minecraft-works/pvc-trades); read it before changing
anything that talks to the server. Unknown message types and fields must be
ignored.

## Commands

| Command | What it does |
|---------|--------------|
| `gradlew build` | Compile, unit tests, remapped jar in `build/libs` |
| `gradlew test` | Unit tests (JUnit 5) |
| `gradlew runClient` | Development client |

The project sits in OneDrive, which can lock `build/`: if Gradle cannot
delete a directory there, delete it and run again.

## Where code goes

```
src/main/java/com/minecraftworks/pvctrades/
├── PvcTradesClient.java  Entrypoint: events, /pvctrades commands, HUD registration
├── SyncController.java   Glue on the client thread: connection lifecycle, route, tick-off, pairing
├── RouteHud.java         The route on screen (HudElementRegistry)
├── ModConfig.java        config/pvctrades.json: sync URL, servers, HUD toggle, token
├── sync/                 Pure protocol (SyncSession, SyncStore, Entry) and network (SyncConnection, SyncApi)
└── route/                Pure: Stop, Position (worlds, Nether × 8), RoutePlanner, RouteText
```

- `sync/` and `route/` never import Minecraft classes, so they are unit
  tested without the game. Minecraft code stays in the root package.
- Network callbacks are handed to the client thread (`Minecraft.execute`);
  `SyncSession` and `SyncController` are only used there.
- JSON is Gson (bundled with Minecraft); HTTP and WebSocket are
  `java.net.http`. No other dependencies.
- Texts follow the web app's wording (`2× Elytra from Ann`,
  `-40, 70, 15 in the Nether`).

## Testing

- Pure logic gets JUnit tests next to it under `src/test/java`.
- Protocol tests read the examples in `src/test/resources/sync-protocol/examples/`
  (copies of the web repository's `docs/sync-protocol/examples/`).

## Git

Conventional commits (`feat`, `fix`, `refactor`, `test`, `docs`, `chore`, …);
explain why, not what.
