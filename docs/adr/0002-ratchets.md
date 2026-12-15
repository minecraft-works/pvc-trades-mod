# ADR 0002: Ratchets for file and method sizes and unit tests

- Status: accepted
- Date: 2026-12-15
- Scope: the mod's build (`gradlew ratchets`, part of `check`); the web repository's ADR-052 and ADR-053 do
  the same there

## Context

AGENTS.md asks for small classes and unit tests of the pure packages, but
nothing checked either: a class or method could grow without limit, and a new
class in `mapart/` could arrive without a test as long as the package's
coverage floor (90 % lines, 75 % branches over all pure packages) held. The
web repository checks both with ratchets (ADR-052: `lint:size`, ADR-053:
`lint:tests`). Turning hard rules on at once would fail on today's code, and
splitting that code is other work.

## Decision

Two ratchets, run by `gradlew ratchets` (a `Test` task over the
`com.minecraftworks.pvctrades.ratchet` tests in `src/test/java`, which `test`
leaves out) and wired into `check`, so `gradlew build` and CI run them. Each
applies everywhere; today's offenders are listed one by one in a committed
baseline in `ratchets/`, which may only shrink.

### Sizes (`ratchets/size-baseline.json`)

- **Limits:** a file in `src/main/java` holds at most 400 lines of code, a
  method or constructor at most 75. Tests and the game test have no limit (a
  test class is a list of short cases).
- **Counting** (`JavaSource`, javac's own parser through `com.sun.source`): a
  line counts when it holds code, not when it is blank or holds only comments
  or Javadoc (as the web's `lint:size`); string and text block lines are code,
  a blank line in a text block is not. A method counts from its first line
  (annotations included) to its closing brace, with the lambdas and classes in
  it. Lambdas are not measured on their own.
- **Identity:** `Outer.Inner.method`, `Type.constructor`,
  `Type.method > <anonymous>.run` for a class inside a method; a repeated name
  (an overload) gets ` #2` in source order.
- **Baseline:** lines allowed per file (`files`) and per method (`methods`, by
  path then name). Today: no file and two methods
  (`PvcTradesClient.onInitializeClient` 78, `MapArtListing.rows` 81).

### Unit tests (`ratchets/test-presence-baseline.json`)

Every `.java` file in a pure package (`sync`, `route`, `deals`, `report`,
`mapart`, `marker`, `visit`, and any package under them) needs a unit test of
its name plus `Test` in the same package of `src/test/java`
(`route/Stop.java` → `route/StopTest.java`). None is needed for:

- `package-info.java`;
- a file that declares types and constants only: no method, constructor
  (compact ones included) or initializer block with a body, no lambda and no
  method reference anywhere in it (interfaces with abstract methods, records
  without a body, enums of constants). A record that checks or normalises its
  components in a constructor has behaviour and needs a test.

A test under another name does not count (`PieceSeamsTest` tests the seams
through `PieceDetector`, not `SeamJoiner`): add the file's own. Today 26 files
are listed, among them the network classes (`SyncApi`, `ShopDealsFetcher`,
`MapArtIndexFetcher`, which the coverage floor also leaves out) and the
detection stages tested only through `PieceDetector` (`FrameGrid`,
`SeamJoiner`, `FloorLayout`, `PieceBuilder`).

### Failures

`gradlew ratchets` fails on: a file or method over its limit and not listed
(new), longer than listed (grown), shorter than listed (shrunk: lower the
entry, so the room cannot be used again) or listed but no longer over the
limit, renamed or removed (fixed); an untested file not listed, or a listed
one that has a test now, holds types only or is gone.

## Updating the baselines

| Situation | What to do |
|-----------|-----------|
| You split a method or file, or added a test | `gradlew ratchets -PshrinkBaselines`: lowers shorter entries and drops fixed ones (never adds or raises one); commit the baselines |
| You renamed or moved a listed method or file | Move its entry by hand, same number |
| A new file or method passes a limit | Split it; never add an entry |
| A new class in a pure package | Add its unit test, or keep it types only |

An entry is never added or raised to make a check pass. The one exception is a
deliberate change of a limit or a rule, which updates this ADR in the same
change.

## Consequences

- Every main file and method is held at its size today or below; burning the
  baselines down to empty is follow-up work.
- Streams changing a listed method change its entry in the same commit (down
  with `-PshrinkBaselines`, never up).
- The ratchets read the sources, not the classes: a few seconds for the whole
  tree, and they need no Minecraft classes.
- Main-only tooling: the `mc/1.21.11` line has no ratchets (`Backport: no`).
