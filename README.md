# PVC Trades mod

[![CI](https://github.com/minecraft-works/pvc-trades-mod/actions/workflows/ci.yml/badge.svg)](https://github.com/minecraft-works/pvc-trades-mod/actions/workflows/ci.yml)

A small client-side Fabric mod for Minecraft 1.21.11 that shows your
[PVC Trades](https://github.com/minecraft-works/pvc-trades) shopping route in the game.
Fill a cart in the web app and the route appears on your screen on PeacefulVanilla:
a marker over the next stop in the world, with its distance (at the screen's edge
when it is out of view), and the stops after it in a list. Walk up to a shop and the
stop is ticked off on every device. Look at a shop and it lists every offer with its
price, Deal % and stock.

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
| `/pvctrades deals` | Show or hide the shops' deals |
| `/pvctrades maps` | The map art gallery: the pictures the mod collected, to add them to the website |
| `/pvctrades settings` | The settings (also under Mod Menu's settings button) |
| `/pvctrades singleplayer` | Test mode: also show the route in single-player worlds (off by default) |

**Settings** (`/pvctrades settings`, or the settings button in Mod Menu when it is
installed): the route panel on or off, its place (two sliders, left to right and
top to bottom, so any spot such as bottom right) and size, the markers' size, the shop deals,
how far away, and where the offers of the shop you look at show (next to the shop, or a fixed
spot with the same two sliders), whether the chat tells about new map art pictures, and the
single-player test mode. They apply at once and are kept in `config/pvctrades.json`.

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
- **Display**: a square on the next stop with its distance (and ▲/▼ when it is more
  than 8 blocks higher or lower); out of view, an arrow at the screen's edge. The
  square's colour is the stop's world, as on the website: green the overworld, orange
  the Nether. A stop in the other world is marked at its place in yours (the portal
  side). The panel lists the next stops, each with its world's square, as the website's
  trade line: what you hand over → what you get (bold), in all, then the shop, in columns
  lined up across the stops (a long name ends in "…"). No coordinates:
  the marker shows the way. Hidden with F1 and the debug screen.
- **Shop deals**: look at a shop within 24 blocks (`dealsDistance`) that you can see, and
  its label lists its offers as trade lines (price → item, bold); shops you only walk past
  show nothing. Each offer has its Deal % (green good, orange bad, ≈ an estimate) and stock,
  in columns like the panel's. The deals come from the web
  app's hourly snapshot (`GET /shop-deals` of the history Worker, docs/shop-deals.md
  there), fetched at most every 10 minutes while on the server: stock can be an hour old.
- **Tick off**: entering 8 blocks of a stop (horizontally and vertically, as
  on the web) sends `progress` for it; it is only ticked on arrival, so a
  stop unticked elsewhere while you stand there stays open.
- **Add a missing shop**: open the trade window of a server shopkeeper the
  website doesn't list (no shop of the shop deals within a block) and press
  **Add to PVC Trades** under it. Every trade the window shows is sent
  (`POST /shops`); the website lists the shop among the admin shops for everyone
  within about 5 minutes (at a spawn shop the website already has, only the trades
  it lacks). Only trusted accounts publish: anyone else's shop is "sent for review" and
  shows once the site owner trusts their account. Nothing is sent without the button.
- **Map art pictures** (ADR-049 in the web app): the server only sends a map's picture
  for maps in your inventory and in item frames near you, so the mod keeps them as you
  walk past (locked maps, as map art is, and maps a trade window offers), per server in
  `config/pvctrades/map-art/<server>/` (at most 5,000; nothing leaves your computer
  unless you add it). Any picture can be added to the website's Map Art gallery, with
  its name and where you saw it. Linking it to a listed shop's map or bundle (of any colour)
  is optional and also shows it with that trade: the mod links it exactly when that
  shop's trade window offers it, else by its name when a shop within 16 blocks sells a
  map of that name, or you choose. The chat says when new ones came ("6 new map art
  pictures (4 for sale here)"), with **[View]** (a setting turns it off). `/pvctrades maps`
  opens the gallery: All, For sale (linked) and New, a mark for new, on the website ✔
  and sent for review ⏳; the selected picture with where you saw it and its shop's
  offer, **Add to PVC Trades** (`POST /map-art`, one picture; **Add link to PVC Trades**
  for a picture sent before it was linked), **Link to…** (the map and bundle trades of
  the listed shops within 32 blocks) and **Forget**. A listed shop's trade window that
  sells map art gets a **Map art (3 of 5)** button with that shop's pictures. What the
  website shows already (`GET /map-art` of the history Worker, at most every 5 minutes
  while needed) is marked on the website.
- **Adding many at once**: in the gallery, **Ctrl+click** adds a picture to the selection
  or takes it out, **Shift+click** selects the pictures from the last one clicked, a click
  on empty space or **Esc** clears it (a second Esc closes the gallery). With several
  selected (blue border and check) the buttons read **Add 12 to PVC Trades** (those not on
  the website yet) and **Forget 12** (here only). **Add all 40**, under the filters, adds
  every picture the filter shows that isn't sent; click it twice to be sure. Everything you
  add, one or many, joins one queue that sends a request every 2.5 seconds (with the place
  reports, under the server's 30 a minute), waits a minute after a 429, tries a picture
  three times when the server can't be reached, and keeps going when you close the
  gallery. The gallery shows "Adding 7 of 40…" with **Cancel**; when the queue is done
  the chat says once how it went ("Added 38 map art pictures to PVC Trades, 2 failed.").
  A picture that failed says why in its details.
- **Larger pictures**: maps side by side in item frames on one wall (facing the same way,
  up to 16 × 16) are one picture when they continue each other: the mod remembers the
  frames with locked maps you pass (by place, in the cache file, until a frame is seen
  empty or gone), so a wall seen bit by bit still joins, and compares the pixels on both
  sides of each seam, as the maps hang. A seam that clearly continues joins, one that
  clearly doesn't splits; a plain edge (a sign's border) joins only maps made one after
  the other (ids within 256) or with the same name. **Not one picture** in the gallery
  stops a wall from being offered again; its maps stay, to add one by one. Pictures
  collected before this version know no frame: their wall joins once you pass it again. The gallery shows it whole, each map turned as its frame
  turns it, with its size ("3 × 2 maps"); its maps aren't listed again under All. **Add to
  PVC Trades** sends each of its maps the website lacks, then how they hang together
  (`POST /map-art/piece`), through the same queue. The chat counts it as one ("6 new map art pictures (1 larger
  picture, 4 for sale here)"). Frames on a floor or ceiling join by the same rules; which
  way is up there comes from the maps' names ("Logo TL", "Logo BR"), else as found. A
  part of a larger picture (one column of a wall seen first) is never sent and goes once
  the whole is found.
- **Pictures by their names**: maps named as parts of one picture ("Napoleon 0_0" …
  "Napoleon 1_1" as column_row, "Logo TL/TR/BL/BR", "Castle TM", "Map r1c2", "row 1 col 2")
  make a larger picture even if they never hung together (bought, in your inventory),
  also from pictures collected before; a missing part is an empty cell. "1/4" or "2 of 4"
  give no shape and make none. A wall with the same maps wins.
- **Where map art hangs**: once a picture or larger picture is on the website (yours or
  someone else's), each item frame you pass where it hangs more than 8 blocks from the
  places sent before is sent too (`POST /map-art/seen`, at most once a minute, no chat),
  so the website's Map Art page can list every place to see it.
- **Player name**: sets `prefs.player` so the web knows who "me" is.
- **Connection**: one WebSocket while on the server; reconnects with backoff
  (1 s doubling to 60 s, jitter) and `since`, resends unacknowledged changes,
  pings every 50 s. A removed device (4003) or bad token (4001) is forgotten.

- **Live position**: while a website page is open (`watchers`), the mod sends where you are
  and look (`presence`): up to four times a second while you move or turn, every 5 s while
  you stand still. The website's live navigation and Nearby follow it instead of the map
  server's delayed positions.

Not yet: changing the cart from the game.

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
`docs/sync-protocol/examples/` in the web app's repository, and its shop deals
and map art index examples (`src/test/resources/shop-deals/`, `src/test/resources/map-art/`).

## Releases

Every push and pull request is built and tested, including a game test in a
real client. Raising `mod_version` in `gradle.properties` on `main` releases
it: CI publishes the tested jar as a GitHub release. To publish to Modrinth
too, create the project there, set `modrinth_project` in `gradle.properties`
and add a `MODRINTH_TOKEN` repository secret (a Modrinth personal access
token with the "Create versions" scope).
## License

MIT
