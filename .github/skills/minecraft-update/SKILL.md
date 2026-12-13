---
name: minecraft-update
description: Use when moving the mod to a new Minecraft version or a new Fabric Loader, Fabric API or Loom version (gradle.properties, gradle/libs.versions.toml), or when Minecraft or Fabric API names no longer compile.
---

# Minecraft update

Minecraft, Fabric Loader and Fabric API move together, by hand: Dependabot
only updates the build tooling.

## Checklist

0. **Keep the old version**: push a branch `mc/<old version>` at `main`
   before porting (e.g. `mc/1.21.11`), so it stays buildable; port on `main`.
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
   (26.x: `minecraft-merged-deobf-<version>.jar`), and Fabric API's modules in
   `~/.gradle/caches/modules-2/files-2.1/net.fabricmc.fabric-api/` (the
   versions in the `fabric-api` pom), with `javap -cp <jar> <class>`. Mojang
   renamed e.g. `ResourceLocation` to `Identifier` in 1.21.11; 1.21.11 → 26.2:
   `GuiGraphics` → `GuiGraphicsExtractor` (`drawString` → `text`, HUD and
   screen `render` → `extractRenderState`, list entries' `renderContent` →
   `extractContent`), `Minecraft.screen`/`setScreen` → `gui.screen()`/
   `gui.setScreen`, `options.hideGui` → `gui.hud.isHidden()`,
   `gui.getChat()` → `gui.hud.getChat()` (`addClientSystemMessage`),
   `isSingleplayer()` → `isLocalServer()`, `getMainCamera()` →
   `mainCamera()`, `ItemStack.getItemHolder()` → `typeHolder()`,
   `EntityType.X` → `EntityTypes.X`; Fabric's `ClientCommandManager` →
   `ClientCommands`, `Screens.getButtons` → `getWidgets`, the game test's
   `getClientWorld()` → `getConnection()`. Java 25 turns on Error Prone's
   `UnnamedVariable`: an ignored future is `_`.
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
