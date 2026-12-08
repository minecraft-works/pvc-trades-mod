package com.minecraftworks.pvctrades;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** The mod's settings and sync credentials, in {@code config/pvctrades.json}. */
public final class ModConfig {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** The sync Worker. */
    public String syncUrl = "https://pvc-sync.minecraft-works.workers.dev/";
    /** Servers (host names, or the domains they end in) where the mod shows the route and ticks off stops. */
    public List<String> servers = List.of("peacefulvanilla.club");
    /** Whether the route shows on the screen. */
    public boolean hud = true;
    /** The device's token: the only credential of the sync account. Never share it. */
    public String token;
    public String deviceId;

    private transient Path path;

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
        config.path = path;
        return config;
    }

    public void save() {
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.error("Could not save {}", path, e);
        }
    }

    public boolean isPaired() {
        return token != null && token.contains(".");
    }

    /** Whether a server address ({@code host} or {@code host:port}) is one the mod works on. */
    public boolean isTradeServer(String address) {
        if (address == null || servers == null) {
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
