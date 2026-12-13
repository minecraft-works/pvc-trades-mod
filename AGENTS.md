# AGENTS.md

Guide for AI agents (and humans) working on this mod. Keep it accurate: when
you change a convention, a command or the structure, update this file in the
same change.

## Project

Client-only Fabric mod (Minecraft 26.2, unobfuscated: Mojang's names, Loom
`net.fabricmc.fabric-loom` without remapping, Java 25) that shows the PVC Trades route from the
web app's device sync, the deals of the shops around the player, and collects the
map art pictures the server sends to add them to the website. The contracts
are the web repository's `docs/sync-protocol.md`, `docs/shop-deals.md` and
`docs/map-art.md` (minecraft-works/pvc-trades); read them before changing anything that talks to a
server (skill: `sync-protocol`). Unknown message types and fields must be ignored.

## Commands

| Command | What it does |
|---------|--------------|
| `gradlew build` | Everything CI's build job checks: Spotless, Error Prone + NullAway, `-Xlint -Werror`, unit tests, coverage floor; the mod jar in `build/libs` |
| `gradlew spotlessApply` | Format the code (Palantir Java Format, import order, LF) |
| `gradlew test` | Unit tests (JUnit), with the JaCoCo report |
| `gradlew runProductionClientGameTest` | The client game test against the mod jar, as CI runs it; screenshots in `build/run/productionClientGameTest/screenshots/` |
| `gradlew runClientGameTest` | The same test in the development environment (faster to debug) |
| `gradlew installMod` | Build and put the jar in your own game's mods folder, replacing the previous version (close the game first); the folder is `pvcTradesModsDir` in `~/.gradle/gradle.properties` |
| `gradlew runClient` | Development client |
| `gradlew publishMods` | Dry run of a release without `GITHUB_TOKEN`; CI publishes (see Releases) |

**Before you finish a change**: `gradlew build`, plus
`gradlew runProductionClientGameTest` when anything the player sees or the
game wiring changed, and look at the screenshots.

The project may sit in OneDrive, which locks `build/` while Gradle writes to
it. A machine can move the build output with
`pvcTradesModBuildDir=<absolute path>` in `~/.gradle/gradle.properties`
(the dev runs' `build/run` stays in the project).

## Where code goes

```
src/main/java/com/minecraftworks/pvctrades/
├── PvcTradesClient.java  Entrypoint: events, /pvctrades commands, HUD registration
├── SyncController.java   Glue on the client thread: connection lifecycle, route, tick-off, pairing
├── RouteHud.java         The route panel: the open stops (HudElementRegistry)
├── WorldMarkerHud.java   Markers at places' screen positions: the next stop, the shops' deals
├── DealsController.java  Fetches the shop deals, works out the visible shops (ray casts)
├── ShopReporter.java     "Add to PVC Trades" on the trade window of a shopkeeper the shop deals don't list; hands every trade window opened after using an entity or block to map art
├── MapArtController.java Collects map art pictures once a second (inventory, item frames, item displays, trade window), finds larger pictures, sends everything by itself, the chat line
├── MapArtScreen.java     The map art list (/pvctrades maps): one line per picture or larger picture (ObjectSelectionList), search, status counts, one preview
├── MapArtPreview.java    The list's preview textures (DynamicTexture, the game's map palette): a few at most, released on close
├── MapArtHud.java        "Map art: +3 found" top right (HudElementRegistry) for a few seconds after new map art was saved

├── TextTable.java        Lines on a translucent box with their cells in columns: the panel and the shop labels
├── Palette.java, HudBox.java  HUD colours (the web app's) and rectangles
├── SettingsScreen.java   The settings, built from vanilla OptionInstance widgets (no config library)
├── ModMenuIntegration.java  Mod Menu's settings button (`modmenu` entrypoint; Mod Menu is compile-only)
├── ModConfig.java        config/pvctrades.json: sync URL, servers, HUD toggle, token
├── sync/                 Pure protocol (SyncSession, SyncStore, Entry) and network (SyncConnection, SyncApi)
├── route/                Pure: Stop, Position (worlds, Nether × 8), RoutePlan (route.plan: order, mode dynamic/static, fixed steps), RoutePlanner (open stops by mode; at a stop: within 4 blocks both ways), ArrivalTimer (a stop is reached after 5 s there without leaving, client clock), RouteOptimizer (exact port of the website's computeOptimalOrder), LiveRoute (plans again on a change, a world change or 10 blocks moved), RouteText
├── deals/                Pure: ShopDeals (the document), DealText; network: ShopDealsFetcher
├── report/               Pure: ShopReport, a shop's trades as the body of POST /shops, and whether the shop deals list a place
├── mapart/               Pure: MapColors (hash, raw deflate), Picture, Link, MapArtLinker, MapArtCache (config/pvctrades/map-art/<server>/), MapArtNotice, MapArtReport (POST /map-art), Piece and PieceDetector (larger pictures on walls, floors and ceilings: seams joined by their pixels, MapEdges, or by map ids and names), FrameMemory (frames with locked maps passed), NameHints and NamePieces (larger pictures by their maps' names), MapArtPieceReport (POST /map-art/piece), TradeWindowMaps (a trade window's maps and bundles: exact links, its chat line), MapArtBundleReport and MapArtBundleQueue (POST /map-art/bundles: a listed shop's bundles of maps, once a session and when they change), MapPlace and PlaceQueue (frame places for POST /map-art/seen), MapArtSendQueue (sends everything not on the website by itself, one request at a time: pieces after their maps and once settled, 409/429/retries, 401/403 stop) and RequestPacer (one map art request per 2.5 s), MapArtListing (the list's rows, following the website's pieces; search, counts), FoundIndicator (the HUD's found count and its window), SendProgress (the list header's sending batch, ETA, rate limit wait), MapArtIndex (with the website's pieces' layouts, SitePiece); network: MapArtIndexFetcher
└── marker/               Pure: ScreenPlacement (on screen, or at the edge with an arrow), PanelPosition, TextFit (…)
src/test/                 JUnit tests of the pure packages; protocol, shop deals and map art examples in resources
src/gametest/             Client game test (its own mod, pvctrades-gametest; never published)
```

- A trade reads as the web's trade line, give → get (get bold), with amounts as N×;
  chat sentences keep players' words ("✔ 2× Elytra from Ann").
- World markers are drawn on the HUD at `GameRenderer.projectPointToScreen`,
  not with world rendering, whose API changes every few versions. Whether a
  place is in front of the camera comes from the camera's axes
  (`ScreenPlacement.View`), never from the projected depth: 26.x projects with
  reversed depth, where a place behind the camera gets a depth in range and a
  mirrored x and y. They keep clear of each other and of the panel (`HudBox`).
- `sync/`, `route/`, `deals/`, `report/`, `mapart/` and `marker/` never import Minecraft classes, so they are unit
  tested without the game. Minecraft code stays in the root package.
- Every map art request (`/map-art`, `/map-art/piece`, `/map-art/seen`, `/map-art/bundles`) asks the
  one `RequestPacer` first: the Worker allows 30 a minute for all three.
- Map art (ADR-049 in the web repo) is collected only on the trade server and
  sent by itself with a paired game (`MapArtSendQueue.fill`), only once the
  website's index was asked for, skipping what it shows. Nothing is sent
  again by itself once sent, also when the website removed it (corrections
  happen on the website), except a link learnt since (`Picture.needsLink`).
  No manual add, link or forget UI. Found, not sent, is what the player hears
  of: `FoundIndicator` (HUD, ~4 s, finds add up) and `MapArtNotice` (chat, one
  line at most every 30 s); sending shows only in the list's header
  (`SendProgress`), and the chat says once a session when it stops for good
  (403, not paired). The list draws no thumbnails: one preview texture for the
  selected line, a few kept (`MapArtPreview`). The cache keeps the index in
  memory and the pictures on disk (`MapArtCache.colors` reads one when
  needed); `FORGOTTEN` only comes from files of earlier versions.
- What is collected: `MapArtCache.collects` (locked, offered, every map in a
  frame or display, or a named one carried; not an unlocked unnamed map in the
  inventory). An unlocked map is known by its map id
  (`MapArtCache.seeUnlocked`): a new picture replaces the old, which goes when
  no other map id shows it; its hash is worked out again when a checksum of its
  colours changes, never kept in the locked maps' `hashes`. Item displays are
  collected like frames (`Picture.Kind.FRAME`) but never remembered as frames
  or put on walls. `NameHints` takes a colon as a separator too
  ("RickMap: Bottom Left" → base "RickMap").
- The list follows the website (ADR-049 §11 in the web repo): `MapArtListing.rows`
  lists the index's pieces that use a collected map as the site lays them out,
  hides the mod's unsent pieces the site replaced (a site piece shares a map), and
  every map of a listed piece. A published piece the index doesn't show is settled
  by `MapArtCache.markOnSite` (index reads after its `sentAt`, a 304 included):
  covered (`Piece.coveredBy`, the site piece holding the most of its maps) or, after
  `ON_SITE_WITHIN_MS` (20 min: the index's edge cache) with none of its maps in a site
  piece, removed (`isRemovedOnSite`; an on-site piece leaving the index at once).
  Settled pieces are listed muted ("part of X", "removed on site") without claiming
  their maps, never sent again, and on site again when the index shows their key. The
  file keeps their state "sent" with `coveredBy`/`removed` beside it, so earlier
  versions don't resend; an unknown stored state reads as sent ("linked" as new).
  Sending is unchanged: the Worker ignores a mod piece overlapping one laid
  out by hand.
- Larger pictures come from walls only: a wall's "right" as seen facing it is
  the frame's facing turned counter-clockwise, a map's rotation is
  `ItemFrame.getRotation() % 4` quarter turns clockwise (both checked by the
  game test's screenshot `pvctrades-map-art-wall`). Floors and ceilings (same
  facing and y) are tried in the 4 turns and both rotation directions: the
  direction comes from the seams, the turn only from the names (`NameHints`;
  turning the whole picture keeps every seam), else the first. `MapEdges.source`
  is that turn, used by the seams and the list's preview alike. Walls are
  found among the remembered frames within 96 blocks (`FrameMemory`), only when
  they changed. Seams (`MapEdges.Seam`): `strong()` (informative, ratio of the
  colour change across the seam to the change from each edge to the line inside
  its map ≤ 1.5, and at least 10 % of the non-background edge pixels go on)
  joins any two maps; otherwise only one series joins (`NameHints.sameSeries`:
  both unnamed with ids within 256, or names alike once places and sequence
  numbers go), unless `broken()`. Thresholds are constants in `MapEdges` and
  `PieceDetector`; they were checked against the live shop wall's pictures
  (`ShopWallTest` keeps those cases with made-up pictures). A piece whose
  maps are all in a larger nearby (or name) piece is a sub-piece
  (`MapArtCache.isSubPiece`): never queued or sent, dropped (also when sent).
  A piece is queued `MapArtSendQueue.SETTLE_MS` after it was found and only once
  all its maps are sent; a 409 resends the named maps in front of it (after
  `CONFLICT_TRIES` rounds it waits). Failures are not for the session: they are
  retried after `FAILED_RETRY_MS` / `REFUSED_RETRY_MS`. A changed layout is a new
  key, so it is sent again.
  `NamePieces` builds pieces from position names (`NameHints`) over the whole
  cache, on load and when pictures arrive; maps named only by a place (empty
  base) are grouped by the frames they hang in (touching blocks). A frame piece
  with the same maps wins, unless the names fill their grid untransposed
  (`Piece.namesDecide`) and the wall places the maps otherwise.
- Arrival is the website's rule: within `RoutePlanner.ARRIVAL_DISTANCE` (4 blocks, horizontally and
  vertically, same world) for `ArrivalTimer.DWELL_MS` (5 s, the client's clock) without leaving;
  once a visit. Change both together with the website.
- Every world read from synced or website data goes through `Position.worldId` (the website's
  `getWorldId`: "nether" → `the_nether`, else "end" → `the_end`, else `overworld`): `Position`,
  `Link`, `Picture.Seen`, `MapPlace` and `MapArtIndex.Shop` do it in their constructors. Older
  carts hold the shop feed's names ("World", "World_nether").
- The route's order must match the website's map (same next stop): `RouteOptimizer` is an exact
  port of `src/routing/route-optimizer.ts` (V8's `Math.hypot` to the bit, ties to the earlier
  cart entry, the 2-opt rule and epsilon, the first stop kept: always the nearest), and `SyncStore` keeps a collection in the server's
  order (by revision). `src/test/resources/route/optimizer-vectors.json` holds orders the
  website's code gave; when that file changes on the website, port the change and make new
  vectors with its `computeOptimalOrder` (run it with the web repo's `tsx`).
- Network callbacks are handed to the client thread (`Minecraft.execute`);
  `SyncSession` and `SyncController` are only used there.
- A setting is a field of `ModConfig` (clamped in `load`), an `OptionInstance` in
  `SettingsScreen` with its text in `assets/pvctrades/lang/en_us.json`, and read at
  draw time, so it applies at once. Minecraft's own classes are `@NullMarked`.
- JSON is Gson (bundled with Minecraft); HTTP and WebSocket are
  `java.net.http` (HTTP/1.1). No runtime dependencies beyond Fabric API.
- Texts follow the web app's wording (`2× Elytra from Ann`,
  `-40, 70, 15 in the Nether`).
- The mod acts only on the servers in `ModConfig.servers`, and in single-player
  worlds only in the opt-in test mode (`ModConfig.singleplayer`,
  `/pvctrades singleplayer`): never tick off stops or connect elsewhere.

## Coding conventions

- Every package is `@NullMarked` (JSpecify, `package-info.java`): types are
  non-null unless annotated `@Nullable`, and NullAway fails the build on a
  possible null dereference. Copy a nullable field to a local before
  checking it.
- Error Prone runs on every compilation, as errors with `-Werror`. Don't
  ignore a returned `Future`: handle its failure and assign it to the unnamed
  variable `_` (`CompletableFuture<?> _ = …`). Suppress a check only with a comment saying why.
- Formatting is Spotless's job (Palantir Java Format, 120 columns, imports
  `java`, `javax`, others, `net.minecraft`, `net.fabricmc`,
  `com.minecraftworks`); run `gradlew spotlessApply`, don't format by hand.
- Constants for numbers that mean something (`ARRIVAL_DISTANCE`), Javadoc on
  public types and methods that are not obvious, comments only for why.
- Versions: build tooling in `gradle/libs.versions.toml` (Dependabot updates
  it); Minecraft, Loader and Fabric API in `gradle.properties` (by hand,
  skill: `minecraft-update`).

## Testing

| Code | Test |
|------|------|
| Pure logic (`sync/`, `route/`, `deals/`, `report/`, `mapart/`, `marker/`) | JUnit test next to it in `src/test/java`; coverage floor 90 % lines, 75 % branches (`jacocoTestCoverageVerification`, network classes excluded) |
| Protocol messages | Tests read the examples in `src/test/resources/sync-protocol/examples/` (copies of the web repository's) |
| Shop deals | Tests read `src/test/resources/shop-deals/example.json` (a copy of the web repository's `docs/shop-deals/example.json`) |
| Map art index | Tests read `src/test/resources/map-art/example-index.json` (a copy of the web repository's `docs/map-art/example-index.json`) |
| Game wiring, HUD, tick-off, deals, map art collection and list | `src/gametest/.../RouteClientGameTest.java`: a real client in a flat world, a fresh game directory each run |

- The game test never reaches the real sync server: it hands messages to
  `SyncController.message` / `DealsController.accept` and sets `syncUrl` and
  `historyUrl` to a closed port. It reaches
  the running mod through `PvcTradesClient.running`.
- Check that a new game test can fail (break its expectation once) before
  trusting it.

## Releases

CI (`.github/workflows/ci.yml`) builds and tests every push and pull
request. On `main`, when `mod_version` in `gradle.properties` has no `v<version>`
tag yet, it publishes the tested jar as a GitHub release (tag `v<version>`,
changelog from the commit subjects) and to Modrinth when `modrinth_project` is
set and the `MODRINTH_TOKEN` secret exists. Releasing is raising
`mod_version` (semantic versioning; the jar version is
`<mod_version>+<minecraft_version>`). The previous Minecraft version stays buildable on a
branch `mc/<version>` (`mc/1.21.11`: the 0.4.x releases); CI releases only from `main`.

## Git

Conventional commits (`feat`, `fix`, `perf`, `refactor`, `test`, `docs`,
`chore`, `ci`); explain why, not what. CodeQL and Dependabot run on GitHub.
