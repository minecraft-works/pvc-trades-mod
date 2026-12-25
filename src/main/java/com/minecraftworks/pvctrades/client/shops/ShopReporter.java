package com.minecraftworks.pvctrades.client.shops;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.Level;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;

import com.minecraftworks.pvctrades.ModConfig;
import com.minecraftworks.pvctrades.PvcTradesClient;
import com.minecraftworks.pvctrades.client.mapart.MapArtController;
import com.minecraftworks.pvctrades.client.sync.SyncController;
import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.report.ShopReport;
import com.minecraftworks.pvctrades.report.ShopUpdate;
import com.minecraftworks.pvctrades.report.UnknownShopkeepers;
import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.sync.SyncApi;

/**
 * Adds a server shop the website doesn't list: the player right-clicks a shopkeeper, and when no shop the website
 * knows stands at its place (the shop deals' shops and closed ones), its trade window gets an "Add to PVC Trades"
 * button that reports every trade it offers ({@code POST /shops}); {@link ShopkeeperHints} points such shopkeepers out
 * until then. The website lists it among the admin shops within a few
 * minutes. A server shop the website lists whose window shows other trades (new ones, other prices, or some gone) gets
 * an "Update on PVC Trades" button that reports them again. Only while synced on the trade server. Every trade window
 * opened just after using an entity or a block,
 * with a name tag or not, is also handed to {@link MapArtController}, which looks at its map art offers. Used on the
 * client thread.
 */
public final class ShopReporter {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    /** The trade window opens this soon after the click on its shopkeeper. */
    private static final long WINDOW_OPENS_MS = 3000;
    /** Size of the vanilla trade window, to put the button under it. */
    private static final int WINDOW_HEIGHT = 166;

    private static final int BUTTON_WIDTH = 150;
    private static final int BUTTON_HEIGHT = 20;
    private static final int BUTTON_GAP = 4;

    /**
     * What the player last used that may open a trade window: its name tag ({@code null} for none: a shopkeeper that
     * shows none, or a block such as a sign), whether it is a mob without AI (as shopkeepers are), block and world, and
     * when.
     */
    private record Clicked(@Nullable String name, boolean noAi, BlockPos block, String world, long at) {}

    /** A report button's texts: adding a shop, or updating a listed one. */
    private record Wording(
            String button,
            String tooltip,
            String busy,
            String done,
            String failed,
            String publishedStart,
            String publishedEnd) {}

    private static final Wording ADD = new Wording(
            "Add to PVC Trades",
            "This shop is not on the PVC Trades website. Add it with all its trades, for everyone.",
            "Adding…",
            "Added ✔",
            "Could not add the shop: ",
            "Added ",
            " to PVC Trades. The website lists it within a few minutes.");
    private static final Wording UPDATE = new Wording(
            "Update on PVC Trades",
            "The website shows other trades for this server shop. Send the trades of this window, for everyone.",
            "Updating…",
            "Updated ✔",
            "Could not update the shop: ",
            "Updated ",
            " on PVC Trades. The website shows the new trades within a few minutes.");

    private final SyncController controller;
    private final DealsController deals;
    private final UnknownShopkeepers unknown;
    private final FoundShopsController found;
    private final MapArtController mapArt;
    private final ModConfig config;
    private final Executor clientThread;
    private final Consumer<String> say;
    private final String userAgent;
    private final LongSupplier clock;
    private @Nullable Clicked clicked;
    /** The trade window that got the button, and its shopkeeper: a rebuilt window (a resize) gets it again. */
    private @Nullable Screen offered;

    private @Nullable Clicked offeredShop;

    public ShopReporter(
            SyncController controller,
            DealsController deals,
            UnknownShopkeepers unknown,
            FoundShopsController found,
            MapArtController mapArt,
            ModConfig config,
            Executor clientThread,
            Consumer<String> say,
            String userAgent,
            LongSupplier clock) {
        this.controller = controller;
        this.deals = deals;
        this.unknown = unknown;
        this.found = found;
        this.mapArt = mapArt;
        this.config = config;
        this.clientThread = clientThread;
        this.say = say;
        this.userAgent = userAgent;
        this.clock = clock;
    }

    /**
     * The player used an entity: remember it, with its name tag when it has one and whether it has no AI, as
     * shopkeepers do.
     */
    public void used(Entity entity) {
        Component name = entity.getCustomName();
        clicked = new Clicked(
                name == null || name.getString().isBlank() ? null : name.getString(),
                entity instanceof Mob mob && mob.isNoAi(),
                entity.blockPosition(),
                PvcTradesClient.world(entity.level()),
                clock.getAsLong());
    }

    /** The player used a block: a shop can be a sign or another block, which gets no button. */
    public void used(BlockPos block, Level level) {
        clicked = new Clicked(null, false, block.immutable(), PvcTradesClient.world(level), clock.getAsLong());
    }

    /**
     * A screen opened: a trade window opened just after using an entity or block is handed to map art, which looks at
     * its offers; that of a shopkeeper the website doesn't list ({@link UnknownShopkeepers}, also one added in this
     * game) gets the button. The shop is called by its name tag, or else by the window's title.
     */
    public void opened(Screen screen) {
        if (!(screen instanceof MerchantScreen merchant) || !controller.isInTradeWorld()) {
            return;
        }
        Clicked shop = screen.equals(offered) ? offeredShop : recent(clicked);
        // One click opens one window: a later window (another villager) never takes this shopkeeper's place
        clicked = null;
        if (shop == null) {
            return;
        }
        offered = screen;
        offeredShop = shop;
        Position place = place(shop);
        mapArt.tradeWindowOpened(merchant, place);
        String tag = shop.name();
        String name = tag != null ? tag : merchant.getTitle().getString().strip();
        UnknownShopkeepers.Verdict verdict = unknown.judge(tag, shop.noAi(), place, deals.known());
        if (!controller.isActive() || deals.deals().at() == 0) {
            return;
        }
        if (verdict == UnknownShopkeepers.Verdict.KNOWN) {
            offerUpdate(merchant, tag, shop, place);
            return;
        }
        if (name.isBlank()
                || (verdict != UnknownShopkeepers.Verdict.UNKNOWN && verdict != UnknownShopkeepers.Verdict.REPORTED)) {
            return;
        }
        button(merchant, ADD, pressed -> report(merchant, name, shop, pressed, ADD));
    }

    /**
     * A listed server shop's window gets an "Update on PVC Trades" button once its trades are in and differ from the
     * website's ({@link ShopUpdate}): pressing it reports them again, which replaces a shop added from the game, and adds
     * to a mapper's shop the trades it lacks.
     */
    private void offerUpdate(MerchantScreen merchant, @Nullable String tag, Clicked shop, Position place) {
        ShopDeals.Shop listed = ShopReport.listedShop(deals.deals().shops(), place);
        if (listed == null || !ShopUpdate.isAdmin(listed)) {
            return;
        }
        String listedName = listed.name();
        String name = tag != null
                ? tag
                : listedName != null
                        ? listedName
                        : merchant.getTitle().getString().strip();
        if (name.isBlank()) {
            return;
        }
        Button button = button(merchant, UPDATE, pressed -> report(merchant, name, shop, pressed, UPDATE));
        button.visible = false;
        AtomicBoolean decided = new AtomicBoolean();
        // The trades come a moment after the window opens
        ScreenEvents.afterTick(merchant).register(screen -> {
            if (!decided.get() && !merchant.getMenu().getOffers().isEmpty()) {
                decided.set(true);
                button.visible = ShopUpdate.differs(trades(merchant), listed.offers());
            }
        });
    }

    private static Button button(MerchantScreen screen, Wording wording, Button.OnPress press) {
        int y = Math.min((screen.height + WINDOW_HEIGHT) / 2 + BUTTON_GAP, screen.height - BUTTON_HEIGHT - BUTTON_GAP);
        Button button = Button.builder(Component.literal(wording.button()), press)
                .bounds((screen.width - BUTTON_WIDTH) / 2, y, BUTTON_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.literal(wording.tooltip())))
                .build();
        Screens.getWidgets(screen).add(button);
        return button;
    }

    /** The shopkeeper just clicked, when its window can still be opening. */
    private @Nullable Clicked recent(@Nullable Clicked shop) {
        return shop == null || clock.getAsLong() - shop.at() > WINDOW_OPENS_MS ? null : shop;
    }

    /** The shop at a place was added: no longer pointed out, nor a found shop. */
    private void reported(Position place) {
        unknown.reported(place);
        found.reported(place);
    }

    private static Position place(Clicked shop) {
        BlockPos block = shop.block();
        return new Position(block.getX(), block.getY(), block.getZ(), shop.world());
    }

    private void report(MerchantScreen merchant, String name, Clicked shop, Button button, Wording wording) {
        String token = config.pairedToken();
        if (token == null) {
            return;
        }
        BlockPos block = shop.block();
        ShopReport report =
                new ShopReport(name, block.getX(), block.getY(), block.getZ(), shop.world(), trades(merchant));
        if (!report.isComplete()) {
            say.accept("This shop shows no trades yet: wait a moment and try again.");
            return;
        }
        button.active = false;
        button.setMessage(Component.literal(wording.busy()));
        CompletableFuture<?> _ = new SyncApi(URI.create(config.syncUrl), userAgent)
                .reportShop(token, report.toJson())
                .whenCompleteAsync(
                        (published, error) -> {
                            if (error != null) {
                                LOG.warn("Could not report the shop", error);
                                button.active = true;
                                button.setMessage(Component.literal(wording.button()));
                                say.accept(wording.failed() + reason(SyncApi.cause(error)));
                            } else if (Boolean.TRUE.equals(published)) {
                                reported(place(shop));
                                button.setMessage(Component.literal(wording.done()));
                                say.accept(wording.publishedStart() + report.describe() + wording.publishedEnd());
                            } else {
                                reported(place(shop));
                                button.setMessage(Component.literal("Sent for review ✔"));
                                say.accept("Sent " + report.describe() + " for review: the website shows it once the"
                                        + " site owner trusts your account.");
                            }
                        },
                        clientThread);
    }

    /** A trade window's trades as a report writes them. */
    private static List<ShopReport.Trade> trades(MerchantScreen merchant) {
        List<ShopReport.Trade> trades = new ArrayList<>();
        for (MerchantOffer offer : merchant.getMenu().getOffers()) {
            List<ShopReport.Item> costs = new ArrayList<>();
            for (ItemStack cost : List.of(offer.getCostA(), offer.getCostB())) {
                if (!cost.isEmpty()) {
                    costs.add(item(cost));
                }
            }
            trades.add(new ShopReport.Trade(List.copyOf(costs), item(offer.getResult())));
        }
        return trades;
    }

    /** An item of an offer as the shop feed writes it. */
    private static ShopReport.Item item(ItemStack stack) {
        Component custom = stack.getCustomName();
        ItemLore lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
        Map<String, Integer> enchant = new LinkedHashMap<>();
        // Enchanted books keep theirs as stored enchantments
        for (ItemEnchantments enchantments : List.of(
                stack.getEnchantments(),
                stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY))) {
            for (var entry : enchantments.entrySet()) {
                enchant.put(entry.getKey().getRegisteredName(), entry.getIntValue());
            }
        }
        return new ShopReport.Item(
                ShopReport.itemType(stack.typeHolder().getRegisteredName()),
                custom == null ? "" : custom.getString(),
                lore.lines().stream().map(Component::getString).toList(),
                Collections.unmodifiableMap(enchant),
                stack.getCount());
    }

    private static String reason(Throwable cause) {
        if (cause instanceof SyncApi.SyncApiException refused) {
            return switch (refused.status()) {
                case 401 -> "this game's pairing is no longer valid.";
                case 429 -> "too many shops added. Wait a minute and try again.";
                default -> "the server refused it (" + refused.getMessage() + ").";
            };
        }
        return "could not reach the sync server.";
    }
}
