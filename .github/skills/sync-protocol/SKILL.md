---
name: sync-protocol
description: Use when changing anything in the mod that talks to the PVC Trades servers or reads their data (src/main/java/.../sync, .../deals, .../report and .../mapart: the sync collections cart, route, progress, prefs, presence, pairing, shop reports, map art pictures, or the shop deals), or when the web app's sync protocol, shop deals or map art format changes, so the mod stays compatible with docs/sync-protocol.md, docs/shop-deals.md and docs/map-art.md in minecraft-works/pvc-trades.
---

# Sync protocol

The contract is `docs/sync-protocol.md` in the web repository
(minecraft-works/pvc-trades), with its schemas in `src/contracts/` (generated
as JSON Schemas into `docs/contracts/`) and an example of every message in
`docs/sync-protocol/examples/`. The mod must never break a version 1 server
or client.

## Checklist

1. **Read the contract first**: the doc and the schema for the message or
   collection you touch. Field names are not obvious (`watchers` sends
   `count`, not `watchers`): take them from the schema, never from memory.
2. **Ignore what you don't know**: unknown message types and fields are
   skipped, never an error (`SyncSession.receive`).
3. **Values are absolute**: send the whole new value; a deletion is an entry
   without `v`. Never reuse an `ops` id for different operations.
4. **Keep the examples in step**: when the web repository changes them, set
   `contract.ref` to that web commit, copy `docs/sync-protocol/examples/*.json`
   into `src/test/resources/sync-protocol/examples/` and `docs/contracts/*`
   into `src/test/resources/contracts/`, add any new example to the mapping in
   `ContractSchemaTest`, and run `gradlew build -PwebDocs=<web repo>/docs`
   (`ContractDriftTest` fails on any difference). Tests read the examples
   (`Examples.json(...)`) instead of inventing JSON.
5. **Pure first**: protocol logic goes in `sync/` (no Minecraft imports) with
   a unit test; `client/sync/SyncController` and `RouteController` only wire
   it to the game.
6. **Rate and budget** (ADR-045 in the web repo): presence at most four times a
   second and only while `watchers > 0`; ping every 50 s; reconnect with
   backoff. Every message costs the account-wide Workers budget.
7. **Try it against the real Worker** before merging a protocol change: in
   the web repository run `npm run dev:sync` (the Worker on Node, data in
   memory), make an account with `POST /pvc-trades/api/sync/accounts`, then
   point a client at `http://[::1]:<port>/pvc-trades/api/sync/`. Use `[::1]`,
   not `localhost`: the dev server listens on IPv6 only and Java does not fall
   back. HTTP calls must stay HTTP/1.1 (`SyncApi`): Java's default h2c upgrade
   stalls Node.
8. **Never touch the real server from tests**: the game test hands messages
   to `SyncController.message` and points `syncUrl` at a closed port.
9. **Shop deals** (`GET /shop-deals` of the history Worker, docs/shop-deals.md):
   ask with `If-None-Match` at most every 10 minutes (`DealsController.REFRESH_MS`),
   only while on the trade server; it changes once an hour. Copy
   `docs/shop-deals/example.json` to `src/test/resources/shop-deals/` when it changes.
10. **Shop reports** (`POST /shops`, ADR-048 in the web repo): only when the
    player presses the button, only for a shopkeeper the shop deals don't list,
    and within `ReportedShopSchema`'s limits (`report/ShopReport` cuts values to
    them). The example is `http-shop.json`; `ShopReportTest` must write it exactly.
11. **Map art** (`POST /map-art` of the sync Worker, `GET /map-art` of the
    history Worker, ADR-049 and docs/map-art.md in the web repo): one picture
    per request, sent by itself (paired games) for every picture the
    website's index lacks. Always `map`, `name` (the
    map's own) and `seen`; the link is optional, all or none: the **shop
    deals'** place of the shop and `item` for a `FILLED_MAP` or bundle offer
    of any colour (`BUNDLE`, `RED_BUNDLE`…, as the feed writes it),
    `part`/`parts` only for bundles. Sending a picture again with a link adds
    the link. `map.colors` is base64 of the 16,384 indices as raw deflate.
    `MapArtReportTest` compares with `http-map-art.json` and
    `http-map-art-unlinked.json` after inflating (any deflate level will do:
    only the inflated indices count). The index's `gallery` lists every
    published picture, linked or not, and `pieces` the larger pictures as the
    website shows them (`key`, `name`, `width`, `height`, `cells` as
    `[hash, rotation]` or `null`; laid out by hand there or not): the mod's
    list follows them (`MapArtIndex.SitePiece`, `MapArtListing`,
    `docs/map-art-detection.md`).
12. **Larger pictures** (`POST /map-art/piece`): send the maps first, then
    `width`, `height`, `cells` row by row from the top left as seen facing the
    wall (`{ hash, rotation }` or `null`), `seen` (top-left frame) and `name`.
    The key is SHA-256 of `<w>x<h>:` + cells as `<hash>/<rotation>` or `-`
    joined with `,` (`PieceTest` checks it against the example index). On 409
    `missing-pictures` send those and retry once; on 429 wait a minute.
13. **Places** (`POST /map-art/seen`): `seen.kind` (`frame`, `inventory`,
    `trade`) goes with every `POST /map-art`; a frame's `seen` there and a
    piece's top-left frame count as reported places (`Picture`/`Piece`
    `reportedPlaces`, kept in the cache file). A sent picture or piece seen in
    a frame more than 8 blocks on any axis (or in another world) from every
    reported place is queued (`PlaceQueue`, at most 200) and sent 1–32 at a time
    at most once a minute: 204/202 marks them reported, 400 drops them, anything
    else keeps them. `MapArtPlacesTest` writes `http-map-art-seen.json`.
    Read the index with `If-None-Match` at most every 5 minutes while on the
    trade server. 401/403 on any map art request stops sending for the
    session. Copy `docs/map-art/example-index.json` to
    `src/test/resources/map-art/` when it changes.
