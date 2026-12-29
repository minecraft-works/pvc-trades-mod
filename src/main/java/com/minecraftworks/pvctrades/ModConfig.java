package com.minecraftworks.pvctrades;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minecraftworks.pvctrades.marker.PanelPosition;
import com.minecraftworks.pvctrades.report.FoundShops;

/**
 * The mod's settings and sync credentials, in {@code config/pvctrades.json}: readable by its owner only where the file
 * system has POSIX permissions, since it holds the token.
 */
public final class ModConfig {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String DEFAULT_SYNC_URL = "https://pvc-sync.minecraft-works.workers.dev/";
    private static final String DEFAULT_HISTORY_URL = "https://pvc-history.minecraft-works.workers.dev/";
    public static final int MIN_DEALS_DISTANCE = 8;
    public static final int MAX_DEALS_DISTANCE = 64;
    private static final int DEFAULT_DEALS_DISTANCE = 24;
    public static final int MIN_ADMIN_DISTANCE = 8;
    public static final int MAX_ADMIN_DISTANCE = 1024;
    private static final int DEFAULT_ADMIN_DISTANCE = 128;
    /** Sizes of the panel and the markers, in percent of the game's text. */
    public static final int MIN_SCALE = 50;

    public static final int MAX_SCALE = 200;
    private static final int DEFAULT_SCALE = 100;
    private static final List<String> DEFAULT_SERVERS = List.of("peacefulvanilla.club");
    /** Hosts that may be reached over plain {@code http://}: a sync or history Worker run on this computer. */
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]");
    /** {@code rw-------}: the config holds the token. */
    private static final Set<PosixFilePermission> OWNER_ONLY = PosixFilePermissions.fromString("rw-------");
    /** Right, a third down: across from the route panel. */
    private static final PanelPosition DEFAULT_DEALS_POSITION = new PanelPosition(PanelPosition.MAX, 33);

    /** The sync Worker. */
    public String syncUrl = DEFAULT_SYNC_URL;
    /** The history Worker, which serves the shop deals. */
    public String historyUrl = DEFAULT_HISTORY_URL;
    /** Whether the deals of the shops around the player show next to them. */
    public boolean deals = true;
    /** Shops within this many blocks get a label. */
    public int dealsDistance = DEFAULT_DEALS_DISTANCE;
    /** Whether the offers of the shop looked at show at a fixed place on the screen, not next to the shop. */
    public boolean dealsFixed;
    /** Where the fixed deals box is across, in percent: 0 at the left edge, 100 at the right. */
    public int dealsX = DEFAULT_DEALS_POSITION.x();
    /** Where the fixed deals box is down, in percent: 0 at the top edge, 100 at the bottom. */
    public int dealsY = DEFAULT_DEALS_POSITION.y();
    /** Whether shopkeepers the website doesn't list get a black square, to add them. */
    public boolean unknownShops = true;
    /** Whether the admin shops found stay marked with their distance, as a route stop ({@code /pvctrades admin}). */
    public boolean adminShops = true;
    /** Whether admin shops with trades (black) are marked. */
    public boolean adminTrades = true;
    /** Admin shops with trades within this many blocks are marked; further ones not at all. */
    public int adminTradesDistance = DEFAULT_ADMIN_DISTANCE;
    /** Whether admin shops without offers (grey) are marked. */
    public boolean adminEmpty = true;
    /** Admin shops without offers within this many blocks are marked. */
    public int adminEmptyDistance = DEFAULT_ADMIN_DISTANCE;
    /** Whether admin shops only spotted, not opened yet (striped), are marked. */
    public boolean adminSpotted = true;
    /** Spotted admin shops within this many blocks are marked. */
    public int adminSpottedDistance = DEFAULT_ADMIN_DISTANCE;
    /** Servers (host names, or the domains they end in) where the mod shows the route and ticks off stops. */
    public List<String> servers = DEFAULT_SERVERS;
    /** Whether the chat says when new map art pictures came in. */
    public boolean mapArtNotice = true;
    /** Whether a short line top right says when new map art was found and saved ("Map art: +3 found"). */
    public boolean mapArtHud = true;
    /** Whether the route shows on the screen. */
    public boolean hud = true;
    /** Whether personal bookmarks show on the screen ({@code /pvctrades bookmark show true|false}). */
    public boolean bookmarks = true;
    /** Whether far bookmarks on the top bar show their labels (always on by default; configurable). */
    public boolean bookmarkFarLabels = true;
    /** How far across the route panel is, in percent: 0 at the left edge, 100 at the right. */
    public int panelX = PanelPosition.DEFAULT.x();
    /** How far down the route panel is, in percent: 0 at the top edge, 100 at the bottom. */
    public int panelY = PanelPosition.DEFAULT.y();
    /** The named position of version 0.3.0: read once into {@link #panelX} and {@link #panelY}. */
    private @Nullable String panelPosition;
    /** The route panel's size, in percent. */
    public int panelScale = DEFAULT_SCALE;
    /** The size of the markers in the world (the route's and the shops'), in percent. */
    public int markerScale = DEFAULT_SCALE;
    /**
     * Test mode: also active in single-player worlds. Reaching a place there ticks off the
     * stop with the same coordinates in the account, as on the trade server.
     */
    public boolean singleplayer;
    /** The device's token: the only credential of the sync account. Never share it. */
    public @Nullable String token;

    public @Nullable String deviceId;

    private transient @Nullable Path path;

    /** Reads the config, or the defaults when it is missing or unreadable. */
    @SuppressWarnings("NullAway") // Gson may leave fields null whatever their type says
    public static ModConfig load(Path path) {
        ModConfig config = null;
        if (Files.exists(path)) {
            try {
                config = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), ModConfig.class);
            } catch (IOException | JsonParseException e) {
                LOG.warn("Could not read {}, using defaults", path, e);
            }
        }
        if (config == null) {
            config = new ModConfig();
        }
        config.syncUrl = validUrl("syncUrl", config.syncUrl, DEFAULT_SYNC_URL);
        config.historyUrl = validUrl("historyUrl", config.historyUrl, DEFAULT_HISTORY_URL);
        PanelPosition named = config.panelPosition == null ? null : PanelPosition.named(config.panelPosition);
        config.panelPosition = null;
        config.setPanel(named == null ? new PanelPosition(config.panelX, config.panelY) : named);
        PanelPosition deals = new PanelPosition(config.dealsX, config.dealsY);
        config.dealsX = deals.x();
        config.dealsY = deals.y();
        config.panelScale = withinScale(config.panelScale);
        config.markerScale = withinScale(config.markerScale);
        if (config.dealsDistance < MIN_DEALS_DISTANCE || config.dealsDistance > MAX_DEALS_DISTANCE) {
            config.dealsDistance = DEFAULT_DEALS_DISTANCE;
        }
        config.adminTradesDistance = adminDistance(config.adminTradesDistance);
        config.adminEmptyDistance = adminDistance(config.adminEmptyDistance);
        config.adminSpottedDistance = adminDistance(config.adminSpottedDistance);
        if (config.servers == null) {
            config.servers = DEFAULT_SERVERS;
        }
        config.path = path;
        return config;
    }

    /** Whether admin shops of a kind are marked. */
    public boolean adminShown(FoundShops.Kind kind) {
        return adminShops
                && switch (kind) {
                    case TRADES -> adminTrades;
                    case NO_OFFERS -> adminEmpty;
                    case SPOTTED -> adminSpotted;
                };
    }

    /** How near admin shops of a kind are marked, in blocks. */
    public int adminDistance(FoundShops.Kind kind) {
        return switch (kind) {
            case TRADES -> adminTradesDistance;
            case NO_OFFERS -> adminEmptyDistance;
            case SPOTTED -> adminSpottedDistance;
        };
    }

    private static int adminDistance(int blocks) {
        return blocks < MIN_ADMIN_DISTANCE || blocks > MAX_ADMIN_DISTANCE ? DEFAULT_ADMIN_DISTANCE : blocks;
    }

    /** Where the route panel is. */
    public PanelPosition panel() {
        return new PanelPosition(panelX, panelY);
    }

    public void setPanel(PanelPosition position) {
        panelX = position.x();
        panelY = position.y();
    }

    /** Where the fixed deals box is ({@link #dealsFixed}). */
    public PanelPosition dealsPosition() {
        return new PanelPosition(dealsX, dealsY);
    }

    /** The URL when {@link #isAllowedUrl allowed}, else the default (blank or missing silently, else with a warning). */
    private static String validUrl(String field, @Nullable String url, String fallback) {
        if (url == null || url.isBlank()) {
            return fallback;
        }
        if (!isAllowedUrl(url)) {
            // Not the value: a mistyped URL could hold something private
            LOG.warn("{} in the config must be an https:// URL (http:// only to localhost), using the default", field);
            return fallback;
        }
        return url.trim();
    }

    /**
     * Whether the mod may talk to a Worker at this URL: {@code https://}, or {@code http://} to this computer
     * ({@code localhost}, {@code 127.0.0.1}, {@code [::1]}: a Worker run locally, the game test), as the requests carry
     * the token.
     */
    static boolean isAllowedUrl(String url) {
        URI uri;
        try {
            uri = new URI(url.trim());
        } catch (URISyntaxException e) {
            return false;
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (scheme == null || host == null || host.isEmpty()) {
            return false;
        }
        return switch (scheme.toLowerCase(Locale.ROOT)) {
            case "https" -> true;
            case "http" -> LOCAL_HOSTS.contains(host.toLowerCase(Locale.ROOT));
            default -> false;
        };
    }

    private static int withinScale(int percent) {
        return percent < MIN_SCALE || percent > MAX_SCALE ? DEFAULT_SCALE : percent;
    }

    public void save() {
        Path target = path;
        if (target == null) {
            return;
        }
        try {
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(target, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.error("Could not save {}", target, e);
            return;
        }
        try {
            restrictToOwner(Files.getFileAttributeView(target, PosixFileAttributeView.class));
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            LOG.warn("Could not make {} readable by its owner only", target, e);
        }
    }

    /**
     * Makes a file readable and writable by its owner only ({@code rw-------}), where the file system has POSIX
     * permissions.
     *
     * @param view the file's POSIX attributes, {@code null} where there are none (Windows): nothing to do
     * @return whether the permissions were set
     */
    static boolean restrictToOwner(@Nullable PosixFileAttributeView view) throws IOException {
        if (view == null) {
            return false;
        }
        view.setPermissions(OWNER_ONLY);
        return true;
    }

    /** The device token when it looks valid ({@code <account id>.<secret>}), else {@code null}: not paired. */
    public @Nullable String pairedToken() {
        String current = token;
        return current != null && current.indexOf('.') > 0 ? current : null;
    }

    public boolean isPaired() {
        return pairedToken() != null;
    }

    /** Forgets the credentials (not saved: call {@link #save()}). */
    public void unpair() {
        token = null;
        deviceId = null;
    }

    /** Whether a server address ({@code host} or {@code host:port}) is one the mod works on. */
    public boolean isTradeServer(@Nullable String address) {
        if (address == null) {
            return false;
        }
        String host = address.trim().toLowerCase(Locale.ROOT).replaceFirst(":\\d+$", "");
        for (String server : servers) {
            String domain = server.toLowerCase(Locale.ROOT);
            if (host.equals(domain) || host.endsWith("." + domain)) {
                return true;
            }
        }
        return false;
    }
}
