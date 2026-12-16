---
name: minecraft-update
description: Use when moving the mod to a new Minecraft version or a new Fabric Loader, Fabric API or Loom version (gradle.properties, gradle/libs.versions.toml), or when Minecraft or Fabric API names no longer compile.
---

# Minecraft update

Minecraft, Fabric Loader and Fabric API move together, by hand: Dependabot
only updates the build tooling.

## Checklist

1. **Versions** from https://fabricmc.net/develop (or
   `https://meta.fabricmc.net/v2/versions/loader` and the Fabric maven):
   `minecraft_version`, `loader_version`, `fabric_api_version` in
   `gradle.properties`; Loom in `gradle/libs.versions.toml`. Pin Loom to a
   release, never a `-SNAPSHOT`.
2. **Loom plugin id**: obfuscated versions (up to 1.21.x) use
   `net.fabricmc.fabric-loom-remap`; unobfuscated ones (26.x) use
   `net.fabricmc.fabric-loom` without remapping. Compare with the matching
   branch of https://github.com/FabricMC/fabric-example-mod.
3. **`fabric.mod.json`**: the `minecraft` range, and `java` if the game's
   Java version changed (also `options.release` and `sourceCompatibility` in
   `build.gradle`).
4. **Check names instead of guessing**: after `gradlew compileJava` fails,
   look the class up in the mapped jar under
   `~/.gradle/caches/fabric-loom/minecraftMaven/.../minecraft-merged-*.jar`
   or `.gradle/loom-cache/remapped_mods` (Fabric API) with
   `javap -cp <jar> <class>`. Mojang renamed e.g. `ResourceLocation` to
   `Identifier` in 1.21.11.
5. **Verify in the game**: `gradlew build` and
   `gradlew runProductionClientGameTest`, then look at the screenshots in
   `build/run/productionClientGameTest/screenshots/` (under
   `pvcTradesModBuildDir` when a machine sets it). The HUD must show the
   route; after the teleport one stop less.
6. **Map colours**: if the version adds `MapColor`s, map art indices go
   above 247. The website checks pictures against its palette
   (`MapColors.PALETTE_SIZE` here, `src/contracts/map-colors.ts` and the sync
   Worker's check there, docs/map-art.md): raise them together, or the mod
   keeps leaving such pictures out. The gallery draws with the game's own
   `MapColor.getColorFromPackedId`, so it needs nothing.
7. **Release**: raise `mod_version` (minor for a new Minecraft version) and
   update the README's Minecraft version.
