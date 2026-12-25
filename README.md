# PVC Trades mod

[![CI](https://github.com/minecraft-works/pvc-trades-mod/actions/workflows/ci.yml/badge.svg)](https://github.com/minecraft-works/pvc-trades-mod/actions/workflows/ci.yml)

A small client-side Fabric mod for Minecraft 26.2 that shows your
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
| `/pvctrades route` | Say how the route is ordered; `/pvctrades route dynamic\|static` switches it for every device |
| `/pvctrades deals` | Show or hide the shops' deals |
| `/pvctrades shopkeepers` | Why the mobs around you with a name tag or without AI have a black square or not (a shop not listed) |
| `/pvctrades admin` | Show or hide the admin shops' markers (they are kept either way) |
| `/pvctrades maps` | The map art the mod collected and sent, one line each, and how sending goes |
| `/pvctrades maps hud on\|off` | Show or hide "Map art: +3 found" top right when new map art is saved (on by default) |
| `/pvctrades settings` | The settings (also under Mod Menu's settings button) |
| `/pvctrades singleplayer` | Test mode: also show the route in single-player worlds (off by default) |

**Settings** (`/pvctrades settings`, or the settings button in Mod Menu when it is
installed): the route panel on or off, its place (two sliders, left to right and
top to bottom, so any spot such as bottom right) and size, the markers' size, the shop deals,
how far away, and where the offers of the shop you look at show (next to the shop, or a fixed
spot with the same two sliders), whether shopkeepers the website doesn't list are pointed out,
the admin shops' markers (all on or off, and black, grey and striped each on or off with its
own distance), whether the chat and the corner tell about new map art found, and the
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

- **Route**: the open stops are the cart's trades bought at least once and not
  collected, in the order of the route's mode (`route.plan`'s `mode`, the same on the
  website and in the game; a switch on either side changes the other):
  - **dynamic** (the default): planned again as you go, short from where you are, the
    next stop always the nearest. A flip's or trade chain's steps (the first `fixed` keys
    of the plan) come first in their order, and the rest is planned from the last of them.
    The order is the website's own (nearest neighbour, then 2-opt on the stops after the
    first, which stays the nearest; Nether × 8 = overworld, height ignored), so the game
    and the website's map show the same next stop. It is planned again when you have moved more than 10 blocks on x or z since
    the last plan, change world, or the cart, the collected stops or the plan change
    (here or on another device).
  - **static**: never changes, keeps its order (e.g. the one a trade chain gave);
    a trade it lacks goes where it adds the least walking, after a flip's or chain's steps.
  - `/pvctrades route` says the mode, `/pvctrades route dynamic` or `static` switches
    it for every device. Static keeps the route you see at that moment. The panel's
    title says "static" while it is.
- **Display**: a square on the next stop with its distance (and ▲/▼ when it is more
  than 8 blocks higher or lower); out of view, an arrow at the screen's edge. The
  square's colour is the stop's world, as on the website: green the overworld, orange
  the Nether. A stop in the other world is marked at its place in yours (the portal
  side). The panel lists the next stops, each with its world's square, as the website's
  trade line: what you hand over → what you get (bold), in all, then the shop, in columns
  lined up across the stops (a long name ends in "…"). No coordinates:
  the marker shows the way. Hidden with F1 and while the debug screen's text (F3) is open; a
  debug option set to always on, such as the hitboxes (F3+B), doesn't hide it.
- **Shop deals**: look at a shop within 24 blocks (`dealsDistance`) that you can see, and
  its label lists its offers as trade lines (price → item, bold); shops you only walk past
  show nothing. Each offer has its Deal % (green good, orange bad, ≈ an estimate) and stock,
  in columns like the panel's. The deals come from the web
  app's hourly snapshot (`GET /shop-deals` of the history Worker, docs/shop-deals.md
  there), fetched at most every 10 minutes while on the server: stock can be an hour old.
- **Tick off**: staying within 4 blocks of a stop (horizontally and vertically, same
  world, as on the web) for 5 seconds without leaving sends `progress` for it; leaving
  starts the 5 seconds over, and the marker counts them down ("12 m · 3 s"). Any open
  stop of the cart ticks, once a visit: a stop unticked elsewhere while you stand there
  stays open until you leave and come back.
- **Add a missing shop**: a shopkeeper the website doesn't list (a mob without AI, as
  the server's shopkeepers are, named or not, and no shop the website knows within a
  block, empty player shops included)
  gets a black square with a light edge over its head (the route marker's, in black) within the deals
  distance, behind walls too, like the route marker (villagers named Lobotomite, frozen by the server's villager optimisation, are
  left out). Open its trade window and press
  **Add to PVC Trades** under it (a shopkeeper without a name tag is added under the
  window's title). Every trade the window shows is sent
  (`POST /shops`); the website lists the shop among the admin shops for everyone
  within about 5 minutes (at a spawn shop the website already has, only the trades
  it lacks). Only trusted accounts publish: anyone else's shop is "sent for review" and
  shows once the site owner trusts their account. Nothing is sent without the button.
  Square and button show only while the game is paired; the setting "Shops not listed"
  turns the square off.
- **Update a server shop**: the trade window of a server shop the website lists whose
  trades there differ from the website's (a new trade, another price, a trade gone) gets
  **Update on PVC Trades**: it reports the window's trades again. A shop added from the
  game takes the new trades (and its 90 days start over); at a spawn shop of the
  community mapper only the trades it lacks are added (the mapper's own stay until its
  weekly refresh). Items the website renames (a "Playtime Certificate" book) are compared
  by their amounts only.
- **Admin shops**: every shopkeeper the mod points out is an admin shop as soon as you
  see it, and so is every server shop the website already lists that you pass (black:
  the website knows its trades). Each keeps a marker like the route's next stop: its
  square, wherever you are in its dimension (never another's). The square is striped
  while only spotted, grey once it answered "This shop currently has no offers" when
  used, black once it opened a trade window (its latest answer counts). Each kind has its
  own setting, on or off and how near it is marked ("Black within", "Grey within",
  "Striped within", default 128 blocks; further ones not at all). In view they are only
  squares, so many stay readable; squares that would overlap become one, and the one
  nearest the crosshair gets its distance and ▲/▼, with "+N" for the others it stands
  for: look at a square to read it. Out of view, the 3 nearest get an arrow with the
  square and the distance at the screen's edge. Each shopkeeper is its own shop, also in
  a row of stalls a block apart. They stay, also once the website lists them (a shop you
  added, the community mapper's weekly refresh), kept across games in
  `config/pvctrades/found-shops.json`, until the shopkeeper is gone from the server:
  when you are within 16 blocks and no shopkeeper stands at its place for about 15
  seconds, the chat says so and its marker goes. The setting "Admin shops" or
  `/pvctrades admin` hides them all (they are still kept).- **Map art pictures** (ADR-049 in the web app): the server only sends a map's picture
  for maps in your inventory and in item frames near you, so the mod keeps them as you
  walk past: locked maps (as map art is), maps a trade window offers, and every map in an
  item frame, locked or not, named or not (older shops hang art they never locked, plazas
  hang walls of area maps; a hung map only changes while someone holds it where it maps).
  Only an unlocked unnamed map in your inventory, an explorer's map in use, is left alone.
  An unlocked map can still change: when it does, its new picture takes the old one's place
  (and is sent), and the list says "unlocked map: may change". Frames of every kind count
  (glow and invisible ones too), and so do maps shown by item displays, each as a picture
  of its own at the display's block (never part of a wall; names like "RickMap: Top Left"
  still make the larger picture). A vanilla server sends no map colours for displays, so
  those are only caught once the game has the map's picture from a frame or inventory.
  They are kept per server in
  `config/pvctrades/map-art/<server>/` (at most 20,000; the index in memory, each picture's
  16 KB read from disk only when needed). With a paired game it sends them all to the
  website's Map Art gallery by itself, with their names and where you saw them: no button.
  Pictures the website shows already (`GET /map-art` of the history Worker, every 5
  minutes) are skipped, and nothing is sent before that index was asked for once. One
  queue sends a request every 2.5 seconds (with the place reports, under the server's 30
  a minute), waits a minute after a 429, tries a picture three times when the server
  can't be reached, and tries it again 5 minutes later (an hour after a refusal). A
  larger picture is only sent once all its maps are; when the server still misses some
  (409) they go again in front of it and it follows, never failing for that. An
  account that may not add map art (401/403) stops sending for the session, quietly;
  one the site owner doesn't trust yet gets "waiting for review" (202). So 1,000 new
  pictures take about 42 minutes. A picture removed on the website stays removed: the
  mod never sends one again by itself (except to add a link it learnt since).
  Corrections (a wrong larger picture, a picture to remove) are made on the website.
- **Links**: a picture is linked to a listed shop's map or bundle (of any colour)
  exactly when that shop's trade window offers it, else by its name when a shop within
  16 blocks sells a map of that name; a link learnt after the picture was sent is sent
  again with it, also when the website has the picture already. The server sends no
  pictures of the maps in a window's bundles (nor of its single maps), but copies share a
  map id, so a slot whose map the mod saw elsewhere (the shop's wall) is linked by its id;
  a map sold on its own and in a bundle keeps its first bundle slot. Any trade window
  opened within 3 seconds of using an entity or a block counts, a shopkeeper without a
  name tag or a sign shop too (the **Add to PVC Trades** button needs a mob without AI);
  its offers are looked at as soon as they come, then every second while it is open.
- **Bundles**: when a listed shop's trade window offers bundles that hold maps, the mod
  tells the website which (`POST /map-art/bundles`: each bundle's type, name and how many
  maps it holds), so a bundle shows a greyed picture icon while nobody has sent its maps'
  pictures. Once per shop a session, and again only when its list changes; one request
  per window opening at most, paced with the other map art requests, tried again a
  minute after a network or server error, dropped when refused.
- **Collectables**: the server's own items you see (lore, a glint on an item that can't be
  enchanted, or a level above the game's: Nerchius Poop, certificates, vouchers, named
  gear; and the dragon egg, one a world) go to the website's Collectables page
  (`POST /collectables`): those in your inventory, the containers you open and trade
  windows without any place, and those in item frames and item displays (also in private
  land) with where they hang, so the page shows them on the map. A dragon egg placed as a
  block within 4 chunks of you is sent with where it stands (looked for every 5 seconds,
  only in the chunk sections whose palette has one). What other players wear or hold is never read. Each item once a
  session, a hung one again only more than 8 blocks from where it was sent; at most once a
  minute, paced with the map art requests.
- **Found**: the server only sends a map's picture near you, so what matters while you
  play is that it was found: it is saved to disk within about a second, and sending goes
  on by itself in the background (also after you quit, next time). Top right, under the
  effect icons, "Map art: +3 found" shows for about 4 seconds after new map art was saved
  ("+1 found (2×2)" for a larger picture; finds a few seconds apart add up), then fades:
  you can move on. Only new map art counts, not what the cache or the website has.
  Hidden with F1, F3 and any open screen; `/pvctrades maps hud off` (or the settings)
  turns it off.
- **Chat**: at most one short line every 30 seconds, however many pictures come: "Map
  art: 7 new found (saved). **[View]**" (a setting turns it off). Sending isn't told in the
  chat, except once when it stops for good: the account may not add map art (403), or
  the game isn't paired. The same setting gives a listed shop's trade window that offers
  map art one line when it opens: "Map art here: 2 maps, 3 bundles (11 maps) · 9 pictures
  known" (known: the mod has the picture of that map id).
- **The list** (`/pvctrades maps`): one line per picture or larger picture (its maps
  aren't listed again): name, size (2×2), status (new, sending, sent, waiting for review,
  on site, failed, part of …, removed on site) and when last seen, newest first, with a search box (names or status)
  and the counts on top. Right of the title, how sending goes, live: "Sending 12 / 40 ·
  ~1 min" over a thin bar (the total grows when more is found meanwhile; one request
  every 2.5 seconds), "waiting (rate limit) 0:42" after a 429, or "All sent". The
  selected line shows one small preview (a larger picture as
  it hangs) with where it was seen and its link. Only the preview makes textures, a few
  at most, released when the list closes.
- **The list follows the website**: once the website's index is in (and again each time
  it is fetched, every 5 minutes), a larger picture the website shows with any of your
  maps is listed as the website has it (its name, size and layout, also one laid out
  there by hand), "on site", and its maps aren't listed again. The website's index is
  cached for up to 15 minutes, so what was sent shows there within about 20: until then
  the list says "sent · shows soon". A larger picture of yours that was published but that
  the website shows as part of another one laid out by hand there (which wins) is listed
  muted as "part of Chess" (that piece's name); one it doesn't show 20 minutes after it
  was sent, with none of its maps in another, was removed there: "removed on site",
  muted, its maps listed on their own. Both are final: never sent again, until the
  website shows their own layout again (then "on site"). A larger picture not sent yet
  whose maps are in a piece on the website is left out; one waiting for review or still
  to send stays. The cache keeps them "sent" with the reason beside it, so an earlier
  version of the mod doesn't send them again. The preview draws the website's
  layout from the pictures this game has; a map it never saw stays empty (nothing is
  downloaded for it).
- **Larger pictures**: maps side by side in item frames on one wall (facing the same way,
  up to 16 × 16) are one picture when they continue each other: the mod remembers the
  frames with collected maps you pass (by place, in the cache file, until a frame is seen
  empty or gone), so a wall seen bit by bit still joins, and compares the pixels on both
  sides of each seam, as the maps hang. A strong seam joins whatever the names: shapes
  and colours go on across it about as much as they change inside each map (Rika over
  Yuuta, Spawn North West over South West). Without one, only maps of one series join,
  unless the seam is clearly broken: named alike but for their place or number ("Choso
  and Yuji 1/2" and "2/2", "Beast (2)" and "(1)", "Top_left" and "Mid_right"), or both
  unnamed and made one after the other (ids within 256: a sign over two maps). So
  separate pictures on plain backgrounds hung edge to edge in a shop stay apart even
  when one artist made them in a row, and an unnamed map beside a named series joins
  only on a strong seam. A frame that was empty (or whose map hadn't loaded) and later
  shows a fitting map makes the wall bigger: a new larger picture, sent. Pictures collected before frames were
  remembered join once you pass their wall again. A larger picture is sent 30 seconds
  after it was found (a wall seen bit by bit is whole by then): each of its maps the
  website lacks, then how they hang together (`POST /map-art/piece`). Seen bigger later
  (more maps, a better layout) it is a new larger picture and is sent again; the part
  found before (one column of a wall) is dropped and never sent again. Frames on a floor
  or ceiling join by the same rules; which way is up there comes from the maps' names
  ("Logo TL", "Logo BR"), else as found.
- **Pictures by their names**: maps named as parts of one picture ("Napoleon 0_0" …
  "Napoleon 1_1" as column_row, "0-1 MOON GALAXY" with the place first, "Logo TL/TR/BL/BR",
  "Castle TM", "Map r1c2", "row 1 col 2") make a larger picture even if they never hung
  together (bought, in your inventory), also from pictures collected before; a missing
  part is an empty cell. "1/4" or "2 of 4" give no shape and make none. Maps named only
  by their place ("Top_left", "Mid_right", "Bot_left", "TL") make one with those hanging
  next to them. When the names fill their whole grid they win over a wall that hangs the
  same maps another way (MOON GALAXY's two maps side by side are still 0-0 over 0-1);
  otherwise the wall wins, as it also knows how each map is turned.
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

Download `pvc-trades-mod-<version>+26.2.jar` from the
[releases](https://github.com/minecraft-works/pvc-trades-mod/releases) and
put it, with [Fabric API](https://modrinth.com/mod/fabric-api) for 26.2, in your
`mods` folder (Fabric Loader 0.18.4 or newer, Java 25). For Minecraft 1.21.11, take
the release of the same version for 1.21.11 (`+1.21.11`, tag `v<version>+1.21.11`);
the branch `mc/1.21.11` builds it.

## Build

Needs a JDK 25 or newer.

```
gradlew build                          # lint, static analysis, unit tests, coverage; jar in build/libs
gradlew build -PwebDocs=<web repo>/docs  # also check the contract copies against the web app's (as CI does)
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
coverage of the pure code drops. The unit tests read copies of the web app's
contract files: the protocol examples in `src/test/resources/sync-protocol/examples/`
(from `docs/sync-protocol/examples/` in its repository), its shop deals and map
art index examples (`src/test/resources/shop-deals/`, `src/test/resources/map-art/`)
and its JSON Schemas, constants and route vectors (`src/test/resources/contracts/`).
With `-PwebDocs` the build also checks that they equal the web app's at the commit
in `contract.ref`.

## Releases

Every push and pull request is built and tested, including a game test in a
real client. Raising `mod_version` in `gradle.properties` on `main` releases
it: CI publishes the tested jar as a GitHub release. The same version on
`mc/1.21.11` releases the 1.21.11 jar (tag `v<version>+1.21.11`). To publish to Modrinth
too, create the project there, set `modrinth_project` in `gradle.properties`
and add a `MODRINTH_TOKEN` repository secret (a Modrinth personal access
token with the "Create versions" scope).
## License

MIT
