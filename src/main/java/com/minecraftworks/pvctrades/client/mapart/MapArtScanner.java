package com.minecraftworks.pvctrades.client.mapart;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.ObjLongConsumer;

import org.jspecify.annotations.Nullable;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import com.minecraftworks.pvctrades.ModConfig;
import com.minecraftworks.pvctrades.PvcTradesClient;
import com.minecraftworks.pvctrades.client.collect.RareBlockScanner;
import com.minecraftworks.pvctrades.client.shops.DealsController;
import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.mapart.FrameMemory;
import com.minecraftworks.pvctrades.mapart.Link;
import com.minecraftworks.pvctrades.mapart.MapArtBundleReport;
import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapHashes;
import com.minecraftworks.pvctrades.mapart.MapPlace;
import com.minecraftworks.pvctrades.mapart.Picture;
import com.minecraftworks.pvctrades.mapart.PieceDetector;
import com.minecraftworks.pvctrades.mapart.ScanPass;
import com.minecraftworks.pvctrades.mapart.TradeWindowMaps;
import com.minecraftworks.pvctrades.report.ShopReport;
import com.minecraftworks.pvctrades.route.Position;

/**
 * Looks at the filled maps the client can see, for {@link MapArtController}: the inventory, item frames (glow and
 * invisible ones too: all are {@link ItemFrame}s among the level's entities), item displays (maps shown large by a
 * server) and the open trade window's offers. A look starts once a second and takes at most {@link #FRAMES_PER_TICK}
 * frames and displays a tick, so a crowded street is spread over a few ticks; a trade window is looked at as soon as
 * its offers come. Every other item it looks at, and those of an open container, go to the website's collectables
 * ({@code items}): with their place in a frame or display, without it elsewhere; so do the rare blocks placed around
 * ({@link RareBlockScanner}), with theirs. Used on the client thread.
 */
final class MapArtScanner {
    /** Ticks from one look's start to the next: once a second. */
    static final int SCAN_TICKS = 20;
    /** Most item frames and displays looked at in one tick (a new map's picture is hashed: 64 took up to 3 ms). */
    static final int FRAMES_PER_TICK = 32;
    /** A remembered frame this close to the player that the client doesn't show is gone. */
    static final double GONE_RADIUS = 24;

    private static final int CHUNK_SHIFT = 4;

    /**
     * What a look found.
     *
     * @param added the hashes of the pictures new to the cache
     * @param waiting the item frames whose map's picture hasn't come yet (and isn't remembered): their walls wait
     * @param framesSeen whether it looked at every frame around (a whole look, not only a trade window's offers)
     */
    record Look(List<String> added, List<PieceDetector.Frame> waiting, boolean framesSeen) {}

    /** The trade window open now, and where its shopkeeper stands. */
    private record TradeWindow(MerchantScreen screen, Position shopkeeper) {}

    private final ModConfig config;
    private final DealsController deals;
    private final Consumer<Component> chat;
    private final ObjLongConsumer<MapArtBundleReport> bundles;
    private final BiConsumer<ItemStack, @Nullable MapPlace> items;
    private final MapHashes hashes = new MapHashes();
    private final ScanPass<Entity> pass = new ScanPass<>(SCAN_TICKS, FRAMES_PER_TICK);
    private final RareBlockScanner rareBlocks = new RareBlockScanner();

    private @Nullable TradeWindow window;
    /** The trade window whose offers were looked at once: its chat line said, its bundles queued. */
    private @Nullable MerchantScreen looked;

    /** The level the look on its way is in, where the player was when it started, and what it found so far. */
    private @Nullable ClientLevel passLevel;

    private Position passFrom = new Position(0, 0, 0, Position.OVERWORLD);
    private List<String> added = new ArrayList<>();
    private List<PieceDetector.Frame> waiting = new ArrayList<>();
    private Set<String> framesSeen = new HashSet<>();

    /**
     * @param chat shows a line in the chat
     * @param bundles gets a listed shop's bundles of maps for the website
     * @param items gets every item looked at, with the frame or display it hangs in, for the website's collectables
     */
    MapArtScanner(
            ModConfig config,
            DealsController deals,
            Consumer<Component> chat,
            ObjLongConsumer<MapArtBundleReport> bundles,
            BiConsumer<ItemStack, @Nullable MapPlace> items) {
        this.config = config;
        this.deals = deals;
        this.chat = chat;
        this.bundles = bundles;
        this.items = items;
    }

    /** A trade window opened: see {@link MapArtController#tradeWindowOpened}. */
    void tradeWindowOpened(MerchantScreen screen, Position shopkeeper) {
        window = new TradeWindow(screen, shopkeeper);
    }

    /** Another cache: the look on its way and the hashes (map ids of another server) go. */
    void reset() {
        hashes.clear();
        pass.cancel();
        passLevel = null;
    }

    /** The player left the server. */
    void left() {
        reset();
        window = null;
        looked = null;
    }

    /**
     * Looks a bit further, each tick on the trade server.
     *
     * @return what was found when a look ended or a trade window's offers came, else {@code null}
     */
    @Nullable Look tick(Minecraft client, ClientLevel level, LocalPlayer player, MapArtCache cache, long now) {
        boolean due = pass.tick();
        if (pass.isRunning() && !level.equals(passLevel)) {
            pass.cancel();
        }
        if (due) {
            start(level, player, cache, now);
            lookInContainer(client);
        }
        String world = PvcTradesClient.world(level);
        for (Entity entity : pass.take()) {
            if (!entity.isRemoved()) {
                look(level, cache, entity, world, now);
            }
        }
        if (pass.finished()) {
            forgetGoneFrames(level, cache, world, now);
            List<String> found = added;
            scanOffers(client, level, player, cache, now, found);
            Look look = new Look(found, waiting, true);
            added = new ArrayList<>();
            waiting = new ArrayList<>();
            framesSeen = new HashSet<>();
            return look;
        }
        if (offersCame(client)) {
            List<String> found = new ArrayList<>();
            scanOffers(client, level, player, cache, now, found);
            return new Look(found, List.of(), false);
        }
        return null;
    }

    /** Starts a look: the inventory at once, the frames and displays a few a tick. */
    private void start(ClientLevel level, LocalPlayer player, MapArtCache cache, long now) {
        String world = PvcTradesClient.world(level);
        passLevel = level;
        passFrom = new Position(player.getX(), player.getY(), player.getZ(), world);
        added = new ArrayList<>();
        waiting = new ArrayList<>();
        framesSeen = new HashSet<>();
        Picture.Seen carried = seen(Picture.Kind.INVENTORY, player.blockPosition(), world);
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            see(level, cache, inventory.getItem(slot), carried, false, now, added);
            items.accept(inventory.getItem(slot), null);
        }
        rareBlocks.look(level, player.blockPosition(), (stack, block) -> items.accept(stack, place(block, world)));
        List<Entity> things = new ArrayList<>();
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof Display.ItemDisplay || entity instanceof ItemFrame) {
                things.add(entity);
            }
        }
        pass.start(things);
    }

    private void look(ClientLevel level, MapArtCache cache, Entity entity, String world, long now) {
        if (entity instanceof Display.ItemDisplay display) {
            // A place to visit like a frame, but scaled and turned at will: one picture each, never part of a wall
            // (its maps' names may still make a larger picture)
            items.accept(display.getItemStack(), place(display.blockPosition(), world));
            see(
                    level,
                    cache,
                    display.getItemStack(),
                    seen(Picture.Kind.FRAME, display.blockPosition(), world),
                    false,
                    now,
                    added);
        } else if (entity instanceof ItemFrame frame) {
            lookAtFrame(level, cache, frame, world, now);
        }
    }

    private void lookAtFrame(ClientLevel level, MapArtCache cache, ItemFrame frame, String world, long now) {
        ItemStack item = frame.getItem();
        BlockPos block = frame.blockPosition();
        items.accept(item, place(block, world));
        String hash = see(level, cache, item, seen(Picture.Kind.FRAME, block, world), false, now, added);
        MapId id = item.is(Items.FILLED_MAP) ? item.get(DataComponents.MAP_ID) : null;
        String facing = frame.getDirection().getSerializedName();
        int x = block.getX();
        int y = block.getY();
        int z = block.getZ();
        framesSeen.add(x + "/" + y + "/" + z + "/" + facing);
        if (hash != null && id != null) {
            cache.rememberFrame(
                    new FrameMemory.Frame(world, x, y, z, facing, frame.getRotation(), hash, id.id(), name(item), now),
                    now);
        } else if (id != null && level.getMapData(id) == null) {
            if (!cache.frames().has(world, x, y, z, facing)) {
                waiting.add(
                        new PieceDetector.Frame(x, y, z, facing, null, true, frame.getRotation(), name(item), id.id()));
            }
        } else {
            // Empty, another item, or a map not collected (unlocked and unnamed)
            cache.forgetFrame(world, x, y, z, facing, now);
        }
    }

    /**
     * Forgets the remembered frames close to where the player was when the look started, in loaded chunks, where no
     * frame hung then: the client sees every frame that close (the server sends entities within 32 blocks at least).
     */
    private void forgetGoneFrames(ClientLevel level, MapArtCache cache, String world, long now) {
        Position from = passFrom;
        for (FrameMemory.Frame frame : cache.frames().near(world, from.x(), from.y(), from.z(), GONE_RADIUS)) {
            if (level.hasChunk(frame.x() >> CHUNK_SHIFT, frame.z() >> CHUNK_SHIFT)
                    && !framesSeen.contains(frame.x() + "/" + frame.y() + "/" + frame.z() + "/" + frame.facing())) {
                cache.forgetFrame(world, frame.x(), frame.y(), frame.z(), frame.facing(), now);
            }
        }
    }

    /** Whether the open trade window's offers came and weren't looked at yet. */
    private boolean offersCame(Minecraft client) {
        TradeWindow open = window;
        return open != null
                && !open.screen().equals(looked)
                && open.screen().equals(client.gui.screen())
                && !open.screen().getMenu().getOffers().isEmpty();
    }

    /**
     * Collects and links the maps the open trade window offers, as themselves or in bundles (their pictures are known
     * by map id when the server sent them elsewhere, e.g. on the shop's wall). The first look once its offers came says
     * in the chat what map art a listed shop offers and queues its bundles for the website.
     */
    private void scanOffers(
            Minecraft client, ClientLevel level, LocalPlayer player, MapArtCache cache, long now, List<String> found) {
        TradeWindow open = window;
        if (open == null || !Objects.equals(client.gui.screen(), open.screen())) {
            return;
        }
        Picture.Seen seen = seen(Picture.Kind.TRADE, player.blockPosition(), PvcTradesClient.world(level));
        List<TradeWindowMaps.Offer> offers = new ArrayList<>();
        List<ItemStack> maps = new ArrayList<>();
        MerchantOffers all = open.screen().getMenu().getOffers();
        for (MerchantOffer offer : all) {
            ItemStack result = offer.getResult();
            for (ItemStack stack : List.of(result, offer.getCostA(), offer.getCostB())) {
                items.accept(stack, null);
            }
            boolean map = result.is(Items.FILLED_MAP);
            List<ItemStack> held = map ? List.of(result) : bundled(result);
            if (held.isEmpty()) {
                continue;
            }
            List<@Nullable Integer> ids = new ArrayList<>();
            for (ItemStack stack : held) {
                MapId id = stack.get(DataComponents.MAP_ID);
                ids.add(id == null ? null : id.id());
            }
            offers.add(new TradeWindowMaps.Offer(map ? Link.FILLED_MAP : itemType(result), name(result), ids));
            maps.addAll(held);
        }
        TradeWindowMaps art = TradeWindowMaps.of(offers);
        List<ShopDeals.Shop> shops = deals.deals().shops();
        art.links(shops, open.shopkeeper()).forEach((id, link) -> cache.offer(id, link, now));
        for (ItemStack map : maps) {
            see(level, cache, map, seen, true, now, found);
        }
        if (all.isEmpty() || open.screen().equals(looked)) {
            return;
        }
        looked = open.screen();
        ShopDeals.Shop shop = ShopReport.listedShop(shops, open.shopkeeper());
        if (shop == null || art.isEmpty()) {
            return;
        }
        String line = art.notice(id -> cache.byMapId(id) != null);
        if (line != null && config.mapArtNotice) {
            chat.accept(Component.literal(line).withStyle(ChatFormatting.WHITE));
        }
        bundles.accept(MapArtBundleReport.of(shop.place(), art.bundles()), now);
    }

    /**
     * Keeps a filled map's picture: a locked one, any a trade window offers, and a named unlocked one that hangs
     * ({@link MapArtCache#collects}); its hash, {@code null} for none. An unlocked map is hashed again whenever its
     * colours change, and its new picture takes the old one's place.
     */
    private @Nullable String see(
            ClientLevel level,
            MapArtCache cache,
            ItemStack stack,
            Picture.Seen seen,
            boolean offered,
            long now,
            List<String> found) {
        if (!stack.is(Items.FILLED_MAP)) {
            return null;
        }
        MapId id = stack.get(DataComponents.MAP_ID);
        MapItemSavedData data = id == null ? null : level.getMapData(id);
        String name = name(stack);
        boolean hung = seen.kind() == Picture.Kind.FRAME;
        if (id == null || data == null || !MapArtCache.collects(data.locked, offered, hung, name)) {
            return null;
        }
        byte[] colors = data.colors;
        String hash = hashes.hash(id.id(), data.locked, colors);
        if (hash == null) {
            return null;
        }
        MapArtCache.Sighting sighting = new MapArtCache.Sighting(hash, id.id(), name, seen);
        boolean art = !data.locked && !offered;
        if (art ? cache.seeUnlocked(sighting, colors, now) : cache.see(sighting, colors, now)) {
            found.add(hash);
        }
        return hash;
    }

    /** The filled maps in a bundle of any colour ({@code BUNDLE}, {@code RED_BUNDLE}â€¦), in its order. */
    private static List<ItemStack> bundled(ItemStack stack) {
        BundleContents contents = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (contents == null || !Link.isBundleType(itemType(stack))) {
            return List.of();
        }
        return contents.itemCopyStream()
                .filter(item -> item.is(Items.FILLED_MAP))
                .toList();
    }

    /** The items of an open container (a chest, a barrel, a furnace…), not the player's own: they were looked at. */
    private void lookInContainer(Minecraft client) {
        if (client.gui.screen() instanceof AbstractContainerScreen<?> screen) {
            for (Slot slot : screen.getMenu().slots) {
                if (!(slot.container instanceof Inventory)) {
                    items.accept(slot.getItem(), null);
                }
            }
        }
    }

    private static MapPlace place(BlockPos block, String world) {
        return new MapPlace(block.getX(), block.getY(), block.getZ(), world);
    }

    private static Picture.Seen seen(Picture.Kind kind, BlockPos block, String world) {
        return new Picture.Seen(kind, block.getX(), block.getY(), block.getZ(), world);
    }

    /** An item's type as the feed writes it, e.g. {@code RED_BUNDLE}. */
    private static String itemType(ItemStack stack) {
        return ShopReport.itemType(stack.typeHolder().getRegisteredName());
    }

    /** An item's custom name as plain text, empty for none. */
    private static String name(ItemStack stack) {
        Component custom = stack.getCustomName();
        return custom == null ? "" : custom.getString();
    }
}
