# Map art detection

How the mod collects map art, finds larger pictures, sends them and lists them
as the website does. The rules are in `AGENTS.md` (map art bullets); the
contract is ADR-049 and `docs/map-art.md` in the web repository
(minecraft-works/pvc-trades). Keep this file accurate in the same change as
the code it describes.

## What is collected

`MapArtCache.collects`: locked, offered, every map in a frame or display, or
a named one carried; not an unlocked unnamed map in the inventory.

- An unlocked map is known by its map id (`MapArtCache.seeUnlocked`): a new
  picture replaces the old, which goes when no other map id shows it; its hash
  is worked out again when a checksum of its colours changes (`MapHashes`),
  never kept in the locked maps' `hashes`.
- Item displays are collected like frames (`Picture.Kind.FRAME`) but never
  remembered as frames or put on walls.
- `NameHints` takes a colon as a separator too ("RickMap: Bottom Left" → base
  "RickMap").

## Walls

Larger pictures come from walls only (`PieceDetector`: the frames' grids in
`FrameGrid`, the groups joined over their seams in `SeamJoiner`, each group as
a picture in `PieceBuilder`).

- A wall's "right" as seen facing it is the frame's facing turned
  counter-clockwise; a map's rotation is `ItemFrame.getRotation() % 4` quarter
  turns clockwise (both checked by the game test's screenshot
  `pvctrades-map-art-wall`).
- Walls are found among the remembered frames (`FrameMemory`) within 96 blocks
  (`MapArtWalls.WALL_RADIUS`), only when they changed (and at least every
  `MapArtWalls.WALLS_EVERY_MS`).
- A look works out at most `SeamJoiner.SEAMS_PER_RUN` new seams (a new street's
  seams took up to 10 ms in one tick); a look that had to leave seams out is thrown
  away and made again at the next, which finds those seams remembered, and after
  `SeamJoiner.LIMITED_RUNS` such looks one works them all out. Larger pictures
  may be found a few seconds later, never otherwise.

## Floors and ceilings

Floors and ceilings (same facing and y) are tried in the 4 turns and both
rotation directions (`FloorLayout`): the direction comes from the seams, the
turn only from the names (`NameHints`; turning the whole picture keeps every
seam), else the first. `MapEdges.source` is that turn, used by the seams and
the list's preview alike.

## Seams

- `MapEdges.Seam.strong()` (informative, ratio of the colour change across the
  seam to the change from each edge to the line inside its map ≤ 1.5, and at
  least 10 % of the non-background edge pixels go on) joins any two maps.
- Otherwise only one series joins (`NameHints.sameSeries`: both unnamed with
  ids within 256, or names alike once places and sequence numbers go), unless
  `broken()`.
- Thresholds are constants in `MapEdges` and `PieceDetector`; they were
  checked against the live shop wall's pictures (`ShopWallTest` keeps those
  cases with made-up pictures).

## Names

`NamePieces` builds pieces from position names (`NameHints`, each name read
once) over the whole cache, on load and when a picture arrives whose name says
where it goes (an unnamed one can't change them); maps named only by a place (empty
base) are grouped by the frames they hang in (touching blocks). A frame piece
with the same maps wins, unless the names fill their grid untransposed
(`Piece.namesDecide`) and the wall places the maps otherwise.

## Sub-pieces

A piece whose maps are all in a larger nearby (or name) piece is a sub-piece
(`MapArtCache.isSubPiece`): never queued or sent, dropped (also when sent).

## Sending

- A piece is queued `MapArtSendQueue.SETTLE_MS` after it was found and only
  once all its maps are sent; a 409 resends the named maps in front of it
  (after `CONFLICT_TRIES` rounds it waits).
- Failures are not for the session: they are retried after `FAILED_RETRY_MS` /
  `REFUSED_RETRY_MS`.
- A changed layout is a new key, so it is sent again.

## The list follows the website

ADR-049 §11 in the web repo. `MapArtListing.rows` lists the index's pieces that
use a collected map as the site lays them out, hides the mod's unsent pieces
the site replaced (a site piece shares a map), and every map of a listed piece.

- **Settling**: a published piece the index doesn't show is settled by
  `MapArtCache.markOnSite` (index reads after its `sentAt`, a 304 included):
  covered (`Piece.coveredBy`, the site piece holding the most of its maps) or,
  after `ON_SITE_WITHIN_MS` (20 min: the index's edge cache) with none of its
  maps in a site piece, removed (`isRemovedOnSite`; an on-site piece leaving
  the index at once).
- Settled pieces are listed muted ("part of X", "removed on site") without
  claiming their maps, never sent again, and on site again when the index
  shows their key.
- The file keeps their state "sent" with `coveredBy`/`removed` beside it, so
  earlier versions don't resend; an unknown stored state reads as sent
  ("linked" as new).
- Sending is unchanged: the Worker ignores a mod piece overlapping one laid
  out by hand.

## Work on the client thread

Everything above runs on the client thread, so it must not make a tick long
while the player flies past hundreds of frames (`FlightClientGameTest` times it
with `WorkTimings` and fails over its budget):

- A look takes at most `MapArtScanner.FRAMES_PER_TICK` (32) frames and displays
  a tick: a new map's picture is hashed (SHA-256 of 16 KB).
- `FrameMemory.near` looks only at the 16 × 16 block columns around a place.
- `MapArtCache.pictures()` is sorted once until a picture comes or goes.
- Saving makes the index's JSON tree on the client thread from each picture's
  and frame's JSON, kept until it changes; the text (megabytes for thousands of
  pictures) is made on the io thread (`MapArtCache.Disk.save`).
- Sending (`MapArtSendQueue.fill`) and settling (`MapArtCache.markOnSite`)
  follow `MapArtCache.sendRevision`, which sightings (a map's place, last
  sighting, name, ids) and frames don't change.
- Linking every picture by name (a new shop deals document) looks only at the
  shops selling a map of that name (`MapArtLinker.Names`).
