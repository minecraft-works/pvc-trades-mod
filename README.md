# PVC Trades mod

[![CI](https://github.com/minecraft-works/pvc-trades-mod/actions/workflows/ci.yml/badge.svg)](https://github.com/minecraft-works/pvc-trades-mod/actions/workflows/ci.yml)

A small client-side Fabric mod for Minecraft 1.21.11 that shows your
[PVC Trades](https://github.com/minecraft-works/pvc-trades) shopping route in the game.
Fill a cart in the web app and the route appears on your screen on PeacefulVanilla:
the next stop with its coordinates, distance and direction, and the stops after it.
Walk up to a shop and the stop is ticked off on every device.

It uses the web app's device sync (ADR-045 there) and implements
[protocol version 1](https://github.com/minecraft-works/pvc-trades/blob/main/docs/sync-protocol.md).

## Use

1. Install the mod (see Install below).
2. In the web app: **Sync → Add a device**. It shows a code such as `ABCD-EFGH`.
3. In the game: `/pvctrades pair ABCD-EFGH`.

| Command | What it does |
|---------|--------------|
| `/pvctrades` or `/pvctrades status` | Paired? Connected? How many stops are open |
| `/pvctrades pair <code>` | Join your sync account with a code from the web app |
| `/pvctrades unpair` | Remove this game from the account and forget its token |
| `/pvctrades hud` | Show or hide the route |
| `/pvctrades singleplayer` | Test mode: also show the route in single-player worlds (off by default) |

These are client commands: they never reach the game server.

The mod only connects, shows the route and ticks off stops on the servers in
`config/pvctrades.json` (`servers`, default `peacefulvanilla.club` and its
subdomains), so a shop at the same coordinates in a single-player world is
never ticked off, unless you turn on the test mode with
`/pvctrades singleplayer`: then a single-player world counts as the trade server,
and reaching a stop's coordinates there ticks it off in your account. The file also holds the device token, the only credential
of the sync account: don't share it.

## What it does

- **Route**: the open stops are the `route.plan` keys that are in the cart
  (bought at least once) and not collected. Without a published route, or
  when the cart has trades the route lacks, the mod orders them itself,
  nearest first from the player (Nether × 8 = overworld).
- **Display**: the first stop with its coordinates, distance and an arrow
  relative to where you look (for a stop in the other world, the way to its
  place in yours: the portal side); then up to four more. Hidden with F1 and
  the debug screen.
- **Tick off**: entering 8 blocks of a stop (horizontally and vertically, as
  on the web) sends `progress` for it; it is only ticked on arrival, so a
  stop unticked elsewhere while you stand there stays open.
- **Player name**: sets `prefs.player` so the web knows who "me" is.
- **Connection**: one WebSocket while on the server; reconnects with backoff
  (1 s doubling to 60 s, jitter) and `since`, resends unacknowledged changes,
  pings every 50 s. A removed device (4003) or bad token (4001) is forgotten.

Not yet: `presence` (live position for the web's navigation), changing the
cart from the game, waypoints in map mods.

## Install

Download `pvc-trades-mod-<version>+1.21.11.jar` from the
[releases](https://github.com/minecraft-works/pvc-trades-mod/releases) and
put it, with [Fabric API](https://modrinth.com/mod/fabric-api), in your
`mods` folder (Fabric Loader 0.17 or newer).

## Build

Needs a JDK 21 or newer (CI uses 25).

```
gradlew build                          # lint, static analysis, unit tests, coverage; jar in build/libs
gradlew runProductionClientGameTest    # the release jar in a real client; screenshots in build/run/
gradlew installMod                     # build and put the jar in your game's mods folder (close the game first)
gradlew runClient                      # a development client
```

`installMod` needs the game's mods folder in `~/.gradle/gradle.properties`, e.g.
`pvcTradesModsDir=C:/Users/<you>/AppData/Roaming/ModrinthApp/profiles/<profile>/mods`.
It removes earlier `pvc-trades-mod-*.jar` files there first: two copies of a mod
stop the game from starting.

`gradlew build` fails on unformatted code (`gradlew spotlessApply` fixes
it), on Error Prone and NullAway findings, on compiler warnings and when
coverage of the pure code drops. The unit tests read the protocol examples in
`src/test/resources/sync-protocol/examples/`, copies of
`docs/sync-protocol/examples/` in the web app's repository.

## Releases

Every push and pull request is built and tested, including a game test in a
real client. Raising `mod_version` in `gradle.properties` on `main` releases
it: CI publishes the tested jar as a GitHub release. To publish to Modrinth
too, create the project there, set `modrinth_project` in `gradle.properties`
and add a `MODRINTH_TOKEN` repository secret (a Modrinth personal access
token with the "Create versions" scope).
## License

MIT
