# ADR 0001: Two Minecraft versions, kept as branches with a backport check

- Status: accepted
- Date: 2026-12-13
- Scope: the mod's build and Git workflow (review plan P4-5)

## Context

The mod has two lines:

| Line | Minecraft | Build | Java |
|------|-----------|-------|------|
| `main` (0.5.x) | 26.2, unobfuscated: Mojang's names in the game jar | `net.fabricmc.fabric-loom`, no mappings, `implementation` dependencies, the plain `jar` is the release | 25 |
| `mc/1.21.11` (0.4.x) | 1.21.11, obfuscated | `net.fabricmc.fabric-loom-remap`, `loom.officialMojangMappings()`, `mod*` configurations, `remapJar` (and a remapped game test jar) | 21 |

A change is made on `main` and cherry-picked onto `mc/1.21.11` by hand. The
two lines differ in 25 files, 109 hunks (`git diff mc/1.21.11 main`):

- the build (`build.gradle`: plugin id, mappings, remap tasks, Java level;
  `gradle.properties`, the Loom version, `fabric.mod.json`, CI's Java);
- the Minecraft glue (the HUD, screens, controllers, the game test): Mojang's
  renames from 1.21.11 to 26.x (`GuiGraphics` → `GuiGraphicsExtractor`,
  `render` → `extractRenderState`, `Minecraft.screen` → `gui.screen()`,
  `gui.getChat()` → `gui.hud.getChat()`, `isSingleplayer()` →
  `isLocalServer()`, Fabric's `ClientCommandManager` → `ClientCommands`, …;
  the `minecraft-update` skill lists them);
- the pure packages only where Java 25 is used: unnamed variables (`_`, Java
  22+; Error Prone's `UnnamedVariable` asks for them on 25), 12 places.

Since the lines parted (`8e5d798`), three commits went to `mc/1.21.11`, each
resolved by hand (none carries `-x`, and their patches differ, so `git cherry`
does not see them as the same). Tried on the review's integration branch (16
commits since the split: 3 there already, the port itself skipped), 7 apply
cleanly and 5 do not (the map art split, the game test split and what builds on
them): conflicts pile up in the glue, which is also where most work happens.

How long 1.21.11 must be built is set by PeacefulVanilla, not by us: the mod is
client-side only, so the 1.21.11 line is needed while the server still lets
1.21.11 clients in and players use them. The server's accepted versions are not
recorded in this repository; the line ends when the server requires 26.x (or
newer) clients.

## Options

### 1. Stonecutter (Gradle preprocessor)

[Stonecutter](https://stonecutter.kikugie.dev/) turns the project into one
subproject per version (`versions/<version>/gradle.properties`) sharing `src/`
and one build script, which runs once per version. Source differences are
comments (`//? if >=26.1 { … } else { … }`), swaps and project-wide string
replacements; switching the active version rewrites the files in `src/` (the
other version's code commented out). Its docs show 26.x versions in a tree
beside 1.21.x, build scripts per version since 0.6 (needed here: the two lines
apply different Loom plugins, `fabric-loom` and `fabric-loom-remap`, with
different configurations and jar tasks), and 0.10 needs Java 25 and Kotlin 2.4
for the build (Kotlin DSL by default; Groovy is opt-in, as here). It does no
source remapping: the code must already use each version's names, which is
fine here (Mojang's names on both lines).

- Effort: high, once. Settings and build split into a controller plus two
  version scripts (remap tasks, the remapped game test jar, Java level, Loom
  ids); CI builds and game-tests both versions (twice the minutes); Spotless
  and Error Prone run on the active version only; the ~109 hunks become
  conditionals or replacements; the 12 unnamed variables become conditionals,
  or named variables with a suppression on 26.x.
- Risk: medium. Loom's remap and no-remap pipelines in one Gradle build (two
  plugin ids, Loom's caches and run configurations per subproject), the client
  game test per version, and Palantir formatting around preprocessor comments;
  a mistake shows only in the version not active in the IDE. Every contributor
  (and agent) must learn the comment syntax and switch versions before
  editing.
- Benefit: a change is made once; no backports. Pays off with three or more
  lines, or a long-lived second one.

### 2. ReplayMod's Preprocessor

[Preprocessor](https://github.com/ReplayMod/preprocessor) predates Stonecutter
and does the same with comments, plus source remapping between mapping sets.
That remapping is for obfuscated versions with different mappings (Yarn,
intermediary); 26.x has no mappings to remap from, so its main advantage does
not apply. It comes with its own Gradle setup (used with Architectury Loom or
Essential's toolkit), is less documented, and its syntax is not compatible with
Stonecutter's. Same effort and risk as option 1, for less.

### 3. Branches, plus a CI job that tries the backport

Keep `main` and `mc/1.21.11` as branches. A workflow
(`.github/workflows/backport-check.yml`) runs on every push to `main` (and by
hand): in the runner's checkout it cherry-picks each commit of `main` that the
version branch lacks onto it, one by one, and writes the commits that don't
apply cleanly, with their conflicting files, to the job summary (and a
warning). It pushes nothing and never fails for a conflict. A commit counts as
on the branch already when the branch has one with the same patch, the same
subject, or a `(cherry picked from commit …)` line for it; commits that must
never go there (the port itself) are skipped by a `Backport: no` trailer or the
workflow's `NOT_FOR_BACKPORT` list.

- Effort: low; done. No build change.
- Risk: low. Nothing in the release path changes; the check is read-only. It
  finds textual conflicts, not compile errors (it doesn't build the result): a
  clean cherry-pick can still need a 1.21.11 name.
- Cost: backports stay manual and conflicts in the glue keep coming; the check
  shows them on the push that causes them instead of at release time.

## Decision

Option 3: keep the two branches and add the backport check. The second line
is temporary (it lives only as long as PeacefulVanilla takes 1.21.11
clients), the differences sit in a few glue classes that also change most,
and converting the build to Stonecutter would cost more than the backports it
saves over that time, with real risk in mixing Loom's remap and no-remap
builds.

Revisit (and then prefer Stonecutter to Preprocessor) when any of these holds:

- a third line is needed, e.g. 26.2 kept while `main` moves on (26.3 replaces
  the rendering API, 26.4 changes `GuiGraphicsExtractor`'s methods);
- 1.21.11 must be supported for more than about two more minor releases, or
  the check reports conflicts on most pushes;
- the server's minimum client version is known to stay at 1.21.11 for long.

## Consequences

- Cherry-pick with `-x` (`git cherry-pick -x <sha>`), so the check and people
  see what went across; mark main-only commits with a `Backport: no` trailer.
- After a release on `main`, read the latest backport check's summary,
  backport the listed commits (resolving their conflicts by hand), then build
  and game-test `mc/1.21.11`.
- The review integration (map art split, game test split, the `client/`
  packages) is a large catch-up for `mc/1.21.11`; backporting it soon after it
  reaches `main`, in order, keeps later backports clean.
- When PeacefulVanilla stops taking 1.21.11 clients, keep the line's last
  release, archive the branch and delete the workflow.

## Amendment (2026-12-16): catch up by merging main

The catch-up after 0.6.0 (57 commits, the review's splits and the `client/`
packages among them) was not cherry-picked: `main` was merged into
`mc/1.21.11` instead. The merge's tree is `main` with the 26.2 port
(`ff3a108`) reverted, which Git carried into the moved files on its own
(6 conflicts), the remaining 26.2 names renamed back (the list in the
`minecraft-update` skill) and Java 22's `_` variables named `unused`; then
built and game-tested on 1.21.11. The port stays reverted in later merges,
since a merge only brings what `main` changed since the previous one.

- A catch-up is `git merge main` on the version branch, resolved to that
  version's names; a single fix can still be cherry-picked with `-x`. The
  backport check needs no change: it tries `main`'s commits since the merge
  base, which is the last merged `main`.
- Both lines release the same `mod_version`: CI on `mc/<version>` tags
  `v<mod_version>+<minecraft_version>` (main keeps `v<mod_version>`) and sets
  main's newest release back as GitHub's latest, so `releases/latest` stays
  the 26.2 jar. The changelog runs from the line's previous tag along the
  first parents. 1.21.11 went from 0.4.2 to 0.6.0.
