package com.minecraftworks.pvctrades;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

import java.util.concurrent.Executor;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.loader.api.FabricLoader;

import com.minecraftworks.pvctrades.bookmark.Bookmark;
import com.minecraftworks.pvctrades.client.hud.BookmarkHud;
import com.minecraftworks.pvctrades.client.hud.MapArtHud;
import com.minecraftworks.pvctrades.client.hud.RouteHud;
import com.minecraftworks.pvctrades.client.hud.WorldMarkerHud;
import com.minecraftworks.pvctrades.client.mapart.MapArtController;
import com.minecraftworks.pvctrades.client.screen.SettingsScreen;
import com.minecraftworks.pvctrades.client.shops.DealsController;
import com.minecraftworks.pvctrades.client.shops.FoundShopsController;
import com.minecraftworks.pvctrades.client.shops.ShopReporter;
import com.minecraftworks.pvctrades.client.shops.ShopkeeperHints;
import com.minecraftworks.pvctrades.client.sync.PlayerTravel;
import com.minecraftworks.pvctrades.client.sync.SyncController;
import com.minecraftworks.pvctrades.perf.WorkTimings;
import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.RoutePlan;
import com.minecraftworks.pvctrades.visit.ServerVisit;

/** The client entrypoint: wires sync, the route display and {@code /pvctrades}. */
public final class PvcTradesClient implements ClientModInitializer {
    public static final String MOD_ID = "pvctrades";
    /** The longest device name the sync Worker accepts (MAX_DEVICE_NAME_CHARS, ContractConstantsTest). */
    static final int DEVICE_NAME_MAX = 40;
    /** With {@code -Dpvctrades.timings=true}, the timings are logged and started afresh this often: a minute. */
    private static final int TIMINGS_LOG_TICKS = 20 * 60;

    private static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    /** The mod as it runs, for Mod Menu's settings button and the client game test (src/gametest). */
    public record Running(
            SyncController controller,
            DealsController deals,
            ShopkeeperHints hints,
            FoundShopsController found,
            MapArtController mapArt,
            ModConfig config,
            ServerVisit visit,
            WorkTimings timings) {}

    private static @Nullable Running running;

    /** The mod as it runs; {@code null} before it initialised. */
    public static @Nullable Running running() {
        return running;
    }

    @Override
    public void onInitializeClient() {
        FabricLoader loader = FabricLoader.getInstance();
        ModConfig config = ModConfig.load(loader.getConfigDir().resolve(MOD_ID + ".json"));
        String version = loader.getModContainer(MOD_ID)
                .map(mod -> mod.getMetadata().getVersion().getFriendlyString())
                .orElse("dev");
        String userAgent = "PVC-Trades-Mod/" + version;
        Executor clientThread = task -> Minecraft.getInstance().execute(task);
        SyncController controller = new SyncController(config, clientThread, PvcTradesClient::say, userAgent);
        DealsController deals = new DealsController(config, clientThread, userAgent, System::currentTimeMillis);
        ShopkeeperHints hints = new ShopkeeperHints(controller, deals, config);
        FoundShopsController found = new FoundShopsController(
                controller,
                deals,
                hints.unknown(),
                loader.getConfigDir().resolve(MOD_ID).resolve("found-shops.json"),
                PvcTradesClient::say,
                System::currentTimeMillis);
        MapArtController mapArt = new MapArtController(
                config,
                controller,
                deals,
                PvcTradesClient::say,
                userAgent,
                System::currentTimeMillis,
                loader.getConfigDir().resolve(MOD_ID).resolve("map-art"));
        ShopReporter shops = new ShopReporter(
                controller,
                deals,
                hints.unknown(),
                mapArt,
                config,
                clientThread,
                PvcTradesClient::say,
                userAgent,
                System::currentTimeMillis);
        registerShopEvents(shops, found);

        ServerVisit visit = new ServerVisit(() -> {
            controller.left();
            mapArt.left();
        });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> {
            visit.joined(handler);
            ServerData server = client.getCurrentServer();
            controller.joined(server == null ? null : server.ip, client.isLocalServer());
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            // Minecraft.disconnect empties the client thread's queue, so a queued leave may never run: the next tick
            // then sees the connection gone (ServerVisit.ticked)
            if (client.isSameThread()) {
                visit.disconnected(handler);
            } else {
                client.execute(() -> visit.disconnected(handler));
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> mapArt.stop());
        WorkTimings timings = WorkTimings.system();
        registerTick(timings, visit, controller, deals, hints, found, mapArt);
        ClientCommandRegistrationCallback.EVENT.register(
                (dispatcher, context) -> registerCommands(dispatcher, controller, hints, mapArt, config));
        registerHud(timings, controller, deals, hints, found, mapArt, config);
        running = new Running(controller, deals, hints, found, mapArt, config, visit, timings);
    }

    /** The mod's work each tick; with {@code -Dpvctrades.timings=true} timed and logged every minute. */
    private static void registerTick(
            WorkTimings timings,
            ServerVisit visit,
            SyncController controller,
            DealsController deals,
            ShopkeeperHints hints,
            FoundShopsController found,
            MapArtController mapArt) {
        boolean logTimings = Boolean.getBoolean(WorkTimings.PROPERTY);
        if (logTimings) {
            timings.enable();
        }
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            visit.ticked(client.getConnection());
            tick(client, timings, controller, deals, hints, found, mapArt);
            if (logTimings && timings.count(WorkTimings.Group.TICK) >= TIMINGS_LOG_TICKS) {
                LOG.info(timings.report());
                timings.reset();
            }
        });
    }

    private static void registerHud(
            WorkTimings timings,
            SyncController controller,
            DealsController deals,
            ShopkeeperHints hints,
            FoundShopsController found,
            MapArtController mapArt,
            ModConfig config) {
        RouteHud panel = new RouteHud(controller, config);
        addHud("route", timed(timings, WorkTimings.Section.ROUTE_HUD, panel));
        // Above the panel: the marker looked at may be moved over it
        addHud(
                "markers",
                timed(
                        timings,
                        WorkTimings.Section.MARKER_HUD,
                        new WorldMarkerHud(controller, panel, deals, hints, found, config)));
        addHud("bookmarks", timed(timings, WorkTimings.Section.MARKER_HUD, new BookmarkHud(controller, config)));
        addHud(
                "map_art_progress",
                timed(timings, WorkTimings.Section.MAP_ART_HUD, new MapArtHud(mapArt, config, panel)));
    }

    /** The mod's work of a tick, each part timed ({@link WorkTimings}: off unless asked for). */
    private static void tick(
            Minecraft client,
            WorkTimings timings,
            SyncController controller,
            DealsController deals,
            ShopkeeperHints hints,
            FoundShopsController found,
            MapArtController mapArt) {
        long started = timings.start(WorkTimings.Group.TICK);
        LocalPlayer player = client.player;
        // First the shop looked at, which the presence tells
        deals.tick(controller.isInTradeWorld(), player);
        hints.tick(player);
        found.tick(player, hints.hints(), hints.listedAdmins());
        timings.stop(WorkTimings.Section.DEALS, started);
        started = timings.start(WorkTimings.Group.TICK);
        controller.tick(
                player == null ? null : position(player),
                client.getUser().getName(),
                player == null ? 0 : player.getYRot(),
                player == null ? null : PlayerTravel.of(player),
                deals.looked());
        timings.stop(WorkTimings.Section.SYNC, started);
        started = timings.start(WorkTimings.Group.TICK);
        mapArt.tick(client);
        timings.stop(WorkTimings.Section.MAP_ART, started);
        timings.close(WorkTimings.Group.TICK);
    }

    private static void addHud(String id, HudElement element) {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, id), element);
    }

    /** A HUD element whose drawing is timed; the frame's last one ({@link WorkTimings.Section#MAP_ART_HUD}) ends it. */
    private static HudElement timed(WorkTimings timings, WorkTimings.Section section, HudElement element) {
        return (graphics, delta) -> {
            long started = timings.start(section.group());
            element.extractRenderState(graphics, delta);
            timings.stop(section, started);
            if (section == WorkTimings.Section.MAP_ART_HUD) {
                timings.close(WorkTimings.Group.FRAME);
            }
        };
    }

    /** The player's place, in the protocol's world names. */
    public static Position position(LocalPlayer player) {
        return new Position(player.getX(), player.getY(), player.getZ(), world(player.level()));
    }

    /** A level's world in the protocol's names. */
    public static String world(Level level) {
        if (level.dimension().equals(Level.NETHER)) {
            return Position.NETHER;
        }
        return level.dimension().equals(Level.END) ? Position.END : Position.OVERWORLD;
    }

    /** Using a shopkeeper and what it answers: the Add button, map art in its trade window, admin shops. */
    private static void registerShopEvents(ShopReporter shops, FoundShopsController found) {
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide()) {
                shops.used(entity);
                found.used(entity);
            }
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide()) {
                shops.used(hit.getBlockPos(), level);
            }
            return InteractionResult.PASS;
        });
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            shops.opened(screen);
            found.opened(screen);
        });
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> found.message(message));
    }

    /** {@code /pvctrades shopkeepers}: why the mobs around are marked or not. */
    private static LiteralArgumentBuilder<FabricClientCommandSource> shopkeepersCommand(ShopkeeperHints hints) {
        return literal("shopkeepers").executes(context -> {
            for (String line : hints.describe(context.getSource().getPlayer())) {
                say(line);
            }
            return 1;
        });
    }

    /** {@code /pvctrades bookmark add} and {@code /pvctrades bookmark show true|false}. */
    private static LiteralArgumentBuilder<FabricClientCommandSource> bookmarkCommand(
            SyncController controller, ModConfig config) {
        return literal("bookmark")
                .then(literal("add").executes(context -> {
                    LocalPlayer player = context.getSource().getPlayer();
                    Bookmark created = controller.addBookmark(position(player));
                    sayBookmarkAdded(created);
                    return 1;
                }))
                .then(literal("show")
                        .then(argument("visible", BoolArgumentType.bool()).executes(context -> {
                            boolean visible = BoolArgumentType.getBool(context, "visible");
                            config.bookmarks = visible;
                            config.save();
                            say(visible ? "Bookmarks shown." : "Bookmarks hidden.");
                            return 1;
                        })));
    }

    /** {@code /pvctrades admin}: shows or hides the admin shops' markers (kept either way). */
    private static LiteralArgumentBuilder<FabricClientCommandSource> adminCommand(ModConfig config) {
        return literal("admin").executes(context -> {
            config.adminShops = !config.adminShops;
            config.save();
            say(config.adminShops ? "Admin shops shown with their distance." : "Admin shops hidden (still kept).");
            return 1;
        });
    }

    private static void registerCommands(
            CommandDispatcher<FabricClientCommandSource> dispatcher,
            SyncController controller,
            ShopkeeperHints hints,
            MapArtController mapArt,
            ModConfig config) {
        dispatcher.register(literal(MOD_ID)
                .executes(context -> status(controller))
                .then(literal("status").executes(context -> status(controller)))
                .then(literal("collectables").executes(context -> {
                    say(mapArt.collectablesStatus());
                    return 1;
                }))
                .then(shopkeepersCommand(hints))
                .then(adminCommand(config))
                .then(bookmarkCommand(controller, config))
                .then(literal("maps")
                        .executes(context -> {
                            Minecraft client = context.getSource().getClient();
                            // Queued: the chat screen closes after the command, and would close this one too
                            client.schedule(() -> mapArt.openGallery(client));
                            return 1;
                        })
                        .then(literal("hud")
                                .then(literal("on").executes(context -> mapArtHud(config, true)))
                                .then(literal("off").executes(context -> mapArtHud(config, false)))))
                .then(literal("pair")
                        .then(argument("code", StringArgumentType.greedyString())
                                .executes(context -> {
                                    String name = "Minecraft ("
                                            + context.getSource()
                                                    .getClient()
                                                    .getUser()
                                                    .getName() + ")";
                                    controller.pair(
                                            StringArgumentType.getString(context, "code"),
                                            name.length() > DEVICE_NAME_MAX
                                                    ? name.substring(0, DEVICE_NAME_MAX)
                                                    : name);
                                    return 1;
                                })))
                .then(literal("unpair").executes(context -> {
                    controller.unpair();
                    return 1;
                }))
                .then(literal("route")
                        .executes(context -> routeMode(controller, null))
                        .then(literal("dynamic").executes(context -> routeMode(controller, RoutePlan.Mode.DYNAMIC)))
                        .then(literal("static").executes(context -> routeMode(controller, RoutePlan.Mode.STATIC))))
                .then(literal("hud").executes(context -> {
                    config.hud = !config.hud;
                    config.save();
                    say(config.hud ? "Route shown." : "Route hidden.");
                    return 1;
                }))
                .then(literal("settings").executes(context -> {
                    Minecraft client = context.getSource().getClient();
                    // Queued: the chat screen closes after the command, and would close this one too
                    client.schedule(() -> client.gui.setScreen(new SettingsScreen(null, config, controller)));
                    return 1;
                }))
                .then(literal("deals").executes(context -> {
                    config.deals = !config.deals;
                    config.save();
                    say(config.deals ? "Shop deals shown next to the shops." : "Shop deals hidden.");
                    return 1;
                }))
                .then(literal("singleplayer").executes(context -> {
                    controller.setSingleplayer(!config.singleplayer);
                    say(
                            config.singleplayer
                                    ? "Test mode on: the route also shows in single-player worlds. Reaching a stop's"
                                            + " coordinates there ticks it off in your account."
                                    : "Test mode off: the route only shows on " + String.join(" or ", config.servers)
                                            + ".");
                    return 1;
                })));
    }

    private static int routeMode(SyncController controller, RoutePlan.@Nullable Mode mode) {
        controller.routeMode(mode);
        return 1;
    }

    private static int mapArtHud(ModConfig config, boolean shown) {
        config.mapArtHud = shown;
        config.save();
        say(
                shown
                        ? "New map art found shows top right for a moment (\"Map art: +3 found\")."
                        : "New map art found no longer shows top right; the chat and /pvctrades maps still tell.");
        return 1;
    }

    private static int status(SyncController controller) {
        say(controller.status());
        return 1;
    }

    private static void sayBookmarkAdded(Bookmark bookmark) {
        Minecraft.getInstance()
                .gui
                .hud
                .getChat()
                .addClientSystemMessage(Component.literal("[PVC Trades] ")
                        .withStyle(ChatFormatting.GREEN)
                        .append(Component.literal("■ ").withStyle(Style.EMPTY.withColor(bookmark.rgb())))
                        .append(Component.literal("Bookmark added at " + bookmark.displayLabel() + ".")
                                .withStyle(ChatFormatting.WHITE)));
    }

    private static void say(String text) {
        Minecraft.getInstance()
                .gui
                .hud
                .getChat()
                .addClientSystemMessage(Component.literal("[PVC Trades] ")
                        .withStyle(ChatFormatting.GREEN)
                        .append(Component.literal(text).withStyle(ChatFormatting.WHITE)));
    }
}
