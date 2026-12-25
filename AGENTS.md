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
server (skill: `sync-protocol`). Unknown message types and fields must be ignored,
and so must entries of unknown collections (`SyncSession.COLLECTIONS`).

## Commands

| Command | What it does |
|---------|--------------|
| `gradlew build` | Everything CI's build job checks: Spotless, Error Prone + NullAway, `-Xlint -Werror`, unit tests, coverage floor, ratchets; the mod jar in `build/libs`. `-PwebDocs=<web repo>/docs` adds the contract drift check (CI always passes it) |
| `gradlew spotlessApply` | Format the code (Palantir Java Format, import order, LF) |
| `gradlew test` | Unit tests (JUnit), with the JaCoCo report |
| `gradlew ratchets` | File and method sizes and the pure packages' unit tests against their shrink-only baselines in `ratchets/` (ADR 0002; in `check`); `-PshrinkBaselines` first lowers and drops what was fixed |
| `gradlew runProductionClientGameTest` | The client game tests against the mod jar, as CI runs it (CI retries once on failure); fails unless every test passed (`pvctrades-gametest-passed.txt`) and after 15 min; screenshots in `build/run/productionClientGameTest/screenshots/`. `-PgameTestJfr` records the run with Java Flight Recorder in `build/gametest.jfr` (1 ms samples: `jfr print --events jdk.ExecutionSample`, `jfr view hot-methods`); `-PgameTestTimingScale=2` doubles `FlightClientGameTest`'s time budgets (CI does: 4 vCPUs drawing in software) |
| `gradlew runClientGameTest` | The same tests in the development environment (faster to debug) |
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
├── PvcTradesClient.java  Entrypoint: events, /pvctrades commands, HUD registration (each tick's and frame's work timed by WorkTimings); running() for Mod Menu and the game test
├── ModConfig.java        config/pvctrades.json: sync and history URLs (https:// only), servers, HUD toggle, token; saved rw------- where the file system has POSIX permissions
├── client/sync/          SyncController (glue on the client thread: connection lifecycle, pairing, message dispatch, the presence; the route goes to RouteController), PlayerTravel (how the player moves, the presence's travel), RouteController (between the sync session and route/RouteTicker: reads cart, progress, plan; writes the game log, chat, progress (tick-off) and route.plan (mode switch))
├── client/shops/         DealsController (fetches the shop deals, works out the visible shops: ray casts; the one under the crosshair, the presence's look; every known shop, KnownShops), ShopReporter ("Add to PVC Trades" on the trade window of a shopkeeper the website doesn't know, "Update on PVC Trades" on a listed server shop's whose trades differ (ShopUpdate); hands every trade window opened after using an entity or block to map art), ShopkeeperHints (every 10 ticks the mobs without AI within the deals distance, walls or not, that no known shop stands at, for the HUD's black square; `/pvctrades shopkeepers` says why each is marked or not), FoundShopsController (the admin shops: every shopkeeper pointed out is one, spotted, and every listed server shop's shopkeeper passed, with trades; used, its answer makes it empty or with trades; kept until its shopkeeper is gone from the server (missing 30 looks in a row within 16 blocks); kept in config/pvctrades/found-shops.json, written on its own thread; ordered by distance every 10 ticks for the HUD)
├── client/mapart/        MapArtController (wiring: opens a server's cache off the client thread, finds larger pictures (MapArtWalls), the HUD's found line, the chat line), MapArtScanner (the maps the client sees: inventory, item frames, item displays, trade window; a scan once a second, at most 32 frames and displays a tick, ScanPass; every other item it looks at, and an open container's, goes to the collectables, as do the rare blocks placed around), MapArtSync (map art and the website: send queue, bundles, frame places, collectables (one RequestPacer), index fetch and settling, the list header's progress)
├── client/collect/       ItemReader (a stack as the shop feed writes it, lore as § codes; only the server's items), RareBlockScanner (rare blocks placed near the player, a dragon egg: every 5th look, 4 chunks around, sections whose palette may hold one)
├── client/hud/           RouteHud (the route panel: the open stops), WorldMarkerHud (markers at places' screen positions: the next stop and the admin shops of the player's dimension, each kind by its own setting (in view only squares, the one nearest the crosshair with its distance; at the edge an arrow, the square and the distance: one drawWay; ShopSquares), a striped square over each shopkeeper the website doesn't list not yet an admin shop, the shops' deals), MapArtHud ("Map art: +3 found" top right for a few seconds after new map art was saved), all HudElementRegistry; DebugText (whether the F3 text is open, which they keep clear of: never `showDebugScreen()`, also true for an always-on hitbox option); TextTable (lines on a translucent box, cells in columns: the panel and the shop labels), Palette and HudBox (HUD colours, the web app's, and rectangles), Swatch (a world's square; striped), ShopSquares (found and pointed-out shops' squares: striped, grey, black)
├── client/screen/        SettingsScreen (vanilla OptionInstance widgets, no config library), MapArtScreen (the map art list, /pvctrades maps: one line per picture or larger picture (ObjectSelectionList), search, status counts, one preview), MapArtPreview (its preview textures: DynamicTexture, the game's map palette; a few at most, released on close), ModMenuIntegration (`modmenu` entrypoint; Mod Menu is compile-only)
├── visit/                Pure: ServerVisit (leaves the joined connection once: disconnect event, a tick without it, another join)
├── sync/                 Pure protocol (SyncSession, SyncStore, Entry, PresenceThrottle with Travel and SpeedMeter) and network (SyncConnection, SyncApi)
├── route/                Pure: Stop, CartStops (the cart read as stops once while it stays the same: the route reads it every tick), Position (worlds, Nether × 8), RoutePlan (route.plan: order, mode dynamic/static, fixed steps), RoutePlanner (open stops by mode, as the website's orderRouteItems; at a stop: within 4 blocks both ways), ArrivalTimer (a stop is reached after 5 s there without leaving, client clock; one unticked while the player is there only after they have been away), RouteOptimizer (exact port of the website's computeOptimalOrder), StaticRoute (the website's orderStatic: a missing stop goes where it adds the least walking), CartOrder (orderCartItems), RouteItem, LiveRoute (plans again on a change, a world change or 10 blocks moved), RouteTicker (the route and its tick-off without the game: plans via LiveRoute, reaches stops once a visit via ArrivalTimer, the chat and log lines, switching the mode), RouteLog, RouteText
├── deals/                Pure: ShopDeals (the document, its closed shops' places), DealText, ShopIndex (the shops by 16-block cells: the nearby ones without looking at thousands), KnownShops (every shop's place, closed ones too, by block: is a shopkeeper known); network: ShopDealsFetcher
├── report/               Pure: ShopReport, a shop's trades as the body of POST /shops; FoundShops (the admin shops found: spotted, empty or with trades, the latest answer counting; nearest in the same dimension; JSON); ShopUpdate (whether a listed server shop's window differs from the website: loose match by amounts and type); UnknownShopkeepers (which mobs are a shop the website doesn't list: no AI, not Lobotomite, not known, not reported this game; with the reason, for /pvctrades shopkeepers)
├── mapart/               Pure store: MapColors (hash, raw deflate), Picture, Link, MapArtLinker, MapArtCache (one server's in-memory store, with MapArtPictures, MapArtPieces, MapArtLinks), MapArtFiles (its files in config/pvctrades/map-art/<server>/, opened, read, written and deleted on the io executor), MapArtColors (pictures' colours on the client thread: unsaved and the last 32 read come from memory, others are read on the io executor and handed back), ColorBatch (work that needs many pictures runs again once the missing ones were read), MapHashes, ScanPass (a scan spread over ticks), FrameMemory (frames with locked maps passed)
│                         Detection: MapArtWalls (walls, name pieces, the check after opening), Piece and PieceDetector (larger pictures on walls, floors and ceilings: seams joined by their pixels, MapEdges, or by map ids and names; stages: FrameGrid, SeamJoiner, FloorLayout, PieceBuilder), NameHints and NamePieces (larger pictures by their maps' names), TradeWindowMaps (a trade window's maps and bundles: exact links, its chat line)
│                         Website: MapArtReport (POST /map-art), MapArtPieceReport (POST /map-art/piece), MapArtBundleReport and MapArtBundleQueue (POST /map-art/bundles: a listed shop's bundles of maps, once a session and when they change), MapPlace and PlaceQueue (frame places for POST /map-art/seen), MapArtSendQueue (sends everything not on the website by itself, one request at a time: pieces after their maps and once settled, 409/429/retries, 401/403 stop) and RequestPacer (one map art request per 2.5 s), MapArtIndex (with the website's pieces' layouts, SitePiece), MapArtListing (the list's rows, following the website's pieces; search, counts), MapArtNotice, FoundIndicator (the HUD's found count and its window), SendProgress (the list header's sending batch, ETA, rate limit wait); network: MapArtIndexFetcher
├── collect/              Pure: ServerItems (what is the server's, the website's SERVER_ITEM_RULES), SeenItem (an item as the feed writes it, POST /collectables), LegacyText (a style's § codes), CollectableQueue (each item once a session, a hung one again far from its places; 10 a request, once a minute, the map art pacer)
├── marker/               Pure: ScreenPlacement (on screen, or at the edge with an arrow), PanelPosition, TextFit (…), LabelGroups (markers that overlap: one, the nearest, with +N; the one aimed at)
└── perf/                 Pure: WorkTimings (the mod's work on the client thread per tick and frame, and what it allocates; off unless the game test or `-Dpvctrades.timings=true` turns it on, which logs it every minute)
src/test/                 JUnit tests of the pure packages and the contract tests; copies of the web's contract files in resources; ratchet/ (the ratchets, ADR 0002)
src/gametest/             Client game tests (their own mod, pvctrades-gametest; never published)
docs/                     map-art-detection.md (how map art is found, sent and listed), ADRs (docs/adr/)
ratchets/                 The ratchets' shrink-only baselines: size-baseline.json, test-presence-baseline.json
```

- A trade reads as the web's trade line, give → get (get bold), with amounts as N×;
  chat sentences keep players' words ("✔ 2× Elytra from Ann").
- World markers are drawn on the HUD at `GameRenderer.projectPointToScreen`,
  not with world rendering, whose API changes every few versions. Whether a
  place is in front of the camera comes from the camera's axes
  (`ScreenPlacement.View`), never from the projected depth: 26.x projects with
  reversed depth, where a place behind the camera gets a depth in range and a
  mirrored x and y. They keep clear of each other and of the panel (`HudBox`).
- `sync/`, `route/`, `deals/`, `report/`, `mapart/`, `collect/`, `marker/`, `visit/` and `perf/` never import Minecraft
  classes, so they are unit tested without the game. Minecraft code stays in the root package
  (entrypoint, config) and `client/*`.
- Leaving a world goes through `ServerVisit`: never queue clean-up from the disconnect event with
  `client.execute`, because `Minecraft.disconnect` empties that queue.
- Every map art request (`/map-art`, `/map-art/piece`, `/map-art/seen`, `/map-art/bundles`, and `/collectables`) asks the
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
  selected line, a few kept (`MapArtPreview`). `FORGOTTEN` only comes from files of earlier versions.
- The cache keeps the index in memory and the pictures on disk. The client thread never touches
  the disk: `MapArtFiles` does all of it on the io executor, and `MapArtColors` hands colours back
  on the client thread. Unsaved pictures come from `MapArtCache.unsaved`, which the io thread
  empties once they are written. Nothing is collected until a server's index has been read.
- Ticks and frames run on the client thread: nothing there may parse, copy or sort the whole cart,
  cache or shop list every tick or frame. Keep what is read every tick until it changes (`SyncStore`
  views, `CartStops`, `RouteHud`'s table, `MapArtCache.pictures()`, the pictures' and frames' JSON),
  index what is looked up by place (`ShopIndex`, `FrameMemory.near`), spread large work over ticks
  (`ScanPass`, `SeamJoiner.SEAMS_PER_RUN`) and make large texts off the thread (the cache's index).
  `FlightClientGameTest` fails over its budget; find hot spots with `-PgameTestJfr` or
  `-Dpvctrades.timings=true` (the log gets the timings every minute).
- What is collected (`MapArtCache.collects`), how larger pictures are found (walls, floors, seams,
  names, sub-pieces), when they are sent and settled, and how the list follows the website
  (ADR-049 §11 in the web repo) are in [docs/map-art-detection.md](docs/map-art-detection.md):
  read it before changing them, and keep it in step.
- Arrival is the website's rule: within `RoutePlanner.ARRIVAL_DISTANCE` (4 blocks, horizontally and
  vertically, same world) for `ArrivalTimer.DWELL_MS` (5 s, the client's clock) without leaving;
  once a visit. A stop unticked (its `progress` entry removed, on any device) while the player is
  within its arrival area is not reached again by standing there until the player has been outside
  it since (ADR-050 in the web repo). Change both together with the website.
- The `presence` (`PresenceThrottle`) carries the web's optional `travel` (`Travel`, first match:
  elytra, boat, minecart, horse-like mount, any other mount, swimming or in water, walking:
  `PlayerTravel`), `speed` (`SpeedMeter`: horizontal blocks a second over the last second) and
  `look` (the place of the shop under the crosshair, `DealsController.looked`). A change of travel
  or look is due at once (still at most every 250 ms); the speed only rides along. Leaving the trade
  world sends one `gone` presence while a page watches, before the socket closes.
- Every world read from synced or website data goes through `Position.worldId` (the website's
  `getWorldId`: "nether" → `the_nether`, else "end" → `the_end`, else `overworld`): `Position`,
  `Link`, `Picture.Seen`, `MapPlace` and `MapArtIndex.Shop` do it in their constructors. Older
  carts hold the shop feed's names ("World", "World_nether").
- The route's order must match the website's map (same next stop): `RouteOptimizer` is an exact
  port of `src/routing/route-optimizer.ts` (V8's `Math.hypot` to the bit, ties to the earlier
  cart entry, the 2-opt rule and epsilon, the first stop kept: always the nearest), and `SyncStore`
  keeps a collection in the server's order (by revision). `StaticRoute` and `CartOrder` are exact
  ports of `src/cart/static-route.ts` and `cart-order.ts`. `RouteVectorsTest` replays the web's
  `docs/contracts/{route,cart-order,static-route}-vectors.json` (copied to
  `src/test/resources/contracts/`); when they change, port the change.
- Network callbacks are handed to the client thread (`Minecraft.execute`);
  `SyncSession`, `SyncController` and `RouteController` are only used there.
- A setting is a field of `ModConfig` (clamped in `load`), an `OptionInstance` in
  `SettingsScreen` with its text in `assets/pvctrades/lang/en_us.json`, and read at
  draw time, so it applies at once. syncUrl and historyUrl must be https:// (http:// only to
  localhost, 127.0.0.1, [::1]: a local Worker, the game test); any other value falls back to the
  default with a warning that leaves the value out. Never log the config or the token.
  Minecraft's own classes are `@NullMarked`.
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
| Pure logic (`sync/`, `route/`, `deals/`, `report/`, `mapart/`, `collect/`, `marker/`, `visit/`, `perf/`) | `<Name>Test` in the same package of `src/test/java` (`gradlew ratchets` checks it; `package-info` and types-only files need none); coverage floor 90 % lines, 75 % branches (`jacocoTestCoverageVerification`, network classes excluded) |
| Sizes and test presence | `gradlew ratchets` (in `check`, ADR 0002): at most 400 lines of code per `src/main/java` file and 75 per method (blank and comment lines skipped, as the web's `lint:size`), every pure file with its unit test; today's offenders in `ratchets/*.json`, which only shrink |
| Contract copies | Tests read the copies of the web repository's examples in `src/test/resources/{sync-protocol/examples,shop-deals,map-art}/` (same layout as its `docs/`; `Examples.json`); `ContractDriftTest` compares them with the web's at the commit in `contract.ref` (`gradlew build -PwebDocs=<web repo>/docs`; skipped without it, CI always runs it) |
| Contracts | `src/test/resources/contracts/` (copies of the web's `docs/contracts`): `ContractSchemaTest` validates every example against its JSON Schema (networknt, tests only); outgoing-message tests call `Contracts.assertValid`; `ContractConstantsTest` compares the constants with `constants.json`; `ContractDriftTest` compares the copies with the web's at `contract.ref` |
| Game wiring, HUD, tick-off, deals, map art collection and list | `src/gametest/...`: `RouteClientGameTest`, `DealsClientGameTest`, `ShopUpdateClientGameTest` (opens a real trade window), `MapArtListClientGameTest`, `MapArtCollectionClientGameTest`, each in a new flat world (`GameTestWorld`); `GameTestResults` runs last and reports every failure (the tick-off decisions are unit tested in `route/RouteTickerTest`) |
| The mod's work per tick and frame (stutter) | `FlightClientGameTest`: flies at elytra speed through a market (`FlightMarket`: 280 framed maps, 64 displays, 3,000 listed shops, 50 stops, a cache of 3,000 pictures) twice, timed by `WorkTimings`; fails over its `Budget` (p50/p99 wall time without the collectors' pauses, a generous max as a safety net, allocations), the numbers in the log ("Flight timings") |

- The web repository owns the contract. When it changes, set `contract.ref` to that web commit,
  copy its `docs/{sync-protocol/examples,shop-deals,map-art,contracts}/*.json` into
  `src/test/resources/` with the same layout, port the change, and run
  `gradlew build -PwebDocs=<web repo>/docs`. CI fails on any difference, a missing copy, or a copy
  the web no longer has. A web example the mod deliberately skips goes in
  `ContractDriftTest.NOT_COPIED`, a new contract folder in `ContractDriftTest.FOLDERS`, and a new
  example in `ContractSchemaTest`'s mapping.
- The game test never reaches the real sync server: it hands messages to
  `SyncController.message` / `DealsController.accept` and sets `syncUrl` and
  `historyUrl` to a closed port. It reaches the running mod through `PvcTradesClient.running()`.
- A new game test class is an entrypoint in `src/gametest/resources/fabric.mod.json` before
  `GameTestResults`, and runs its body through `GameTestWorld.run`.
- Check that a new game test can fail (break its expectation once) before
  trusting it.
- The ratchets' baselines only shrink (ADR 0002): a new file or method over a limit is split, a new
  pure class gets its test; never add or raise an entry. After splitting or adding a test, run
  `gradlew ratchets -PshrinkBaselines` and commit the smaller baseline; move a renamed entry by hand.

## Releases

CI (`.github/workflows/ci.yml`) builds and tests every push and pull
request. On `main`, when `mod_version` in `gradle.properties` has no `v<version>`
tag yet, it publishes the tested jar as a GitHub release (tag `v<version>`,
changelog from the commit subjects) and to Modrinth when `modrinth_project` is
set and the `MODRINTH_TOKEN` secret exists. Releasing is raising
`mod_version` (semantic versioning; the jar version is
`<mod_version>+<minecraft_version>`). The previous Minecraft version stays buildable on a
branch `mc/<version>` (`mc/1.21.11`), which releases the same `mod_version` for its
Minecraft version: CI on that branch tags it `v<version>+<minecraft_version>` and keeps
main's release the latest on GitHub. Backports: merge `main` into the branch
(`git merge main`, resolving to that version's names, then build and game-test it; one
release, many commits), or `git cherry-pick -x` a single fix; a main-only commit carries
a `Backport: no` trailer; `backport-check.yml` lists main's commits since the last merge
that don't apply on `mc/1.21.11` (ADR 0001 in `docs/adr/`).

## Git

Conventional commits (`feat`, `fix`, `perf`, `refactor`, `test`, `docs`,
`chore`, `ci`); explain why, not what. CodeQL and Dependabot run on GitHub.
