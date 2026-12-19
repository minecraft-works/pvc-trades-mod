package com.minecraftworks.pvctrades.client.collect;

import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import com.minecraftworks.pvctrades.collect.ServerItems;

/**
 * Finds the rare blocks placed around the player ({@link ServerItems#RARE_TYPES}: a dragon egg on its pedestal), for
 * the website's Collectables page: placed, the item is still where it can be seen. Every {@link #EVERY_LOOKS}th look it
 * goes over the loaded chunks within {@link #RADIUS_CHUNKS} of the player and skips each chunk section whose block
 * palette can't hold one, so a world without one costs next to nothing. Used on the client thread.
 */
public final class RareBlockScanner {
    /** Looks between two searches: the map art scanner looks once a second, so every five seconds. */
    static final int EVERY_LOOKS = 5;
    /** Chunks around the player's searched, each way. */
    static final int RADIUS_CHUNKS = 4;

    private static final int SECTION_SIZE = 16;

    private final Set<Block> rare = ServerItems.RARE_TYPES.stream()
            .map(type ->
                    BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(type.toLowerCase(Locale.ROOT))))
            .filter(block -> !block.equals(Blocks.AIR))
            .collect(Collectors.toUnmodifiableSet());

    private int looks;

    /**
     * A look around: every {@link #EVERY_LOOKS}th one searches the chunks near the player.
     *
     * @param found gets each rare block found, as its item, and where it stands
     */
    public void look(ClientLevel level, BlockPos player, BiConsumer<ItemStack, BlockPos> found) {
        looks = (looks + 1) % EVERY_LOOKS;
        if (looks != 0 || rare.isEmpty()) {
            return;
        }
        int centerX = SectionPos.blockToSectionCoord(player.getX());
        int centerZ = SectionPos.blockToSectionCoord(player.getZ());
        for (int chunkX = centerX - RADIUS_CHUNKS; chunkX <= centerX + RADIUS_CHUNKS; chunkX++) {
            for (int chunkZ = centerZ - RADIUS_CHUNKS; chunkZ <= centerZ + RADIUS_CHUNKS; chunkZ++) {
                LevelChunk chunk = level.getChunkSource().getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
                if (chunk != null) {
                    search(chunk, found);
                }
            }
        }
    }

    private void search(LevelChunk chunk, BiConsumer<ItemStack, BlockPos> found) {
        LevelChunkSection[] sections = chunk.getSections();
        for (int index = 0; index < sections.length; index++) {
            LevelChunkSection section = sections[index];
            // The palette tells at once whether a section may hold one: most never do
            if (section.hasOnlyAir() || !section.maybeHas(this::isRare)) {
                continue;
            }
            BlockPos corner = new BlockPos(
                    chunk.getPos().getMinBlockX(),
                    SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index)),
                    chunk.getPos().getMinBlockZ());
            searchSection(section, corner, found);
        }
    }

    private void searchSection(LevelChunkSection section, BlockPos corner, BiConsumer<ItemStack, BlockPos> found) {
        for (int y = 0; y < SECTION_SIZE; y++) {
            for (int z = 0; z < SECTION_SIZE; z++) {
                for (int x = 0; x < SECTION_SIZE; x++) {
                    BlockState state = section.getBlockState(x, y, z);
                    if (isRare(state)) {
                        found.accept(new ItemStack(state.getBlock().asItem()), corner.offset(x, y, z));
                    }
                }
            }
        }
    }

    private boolean isRare(BlockState state) {
        return rare.contains(state.getBlock());
    }
}
