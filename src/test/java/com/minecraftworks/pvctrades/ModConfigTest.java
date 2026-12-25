package com.minecraftworks.pvctrades;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.abort;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.minecraftworks.pvctrades.marker.PanelPosition;
import com.minecraftworks.pvctrades.report.FoundShops;

class ModConfigTest {
    @Test
    void movesTheNamedPanelPositionOfOlderConfigsToTheSliders(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("pvctrades.json");
        Files.writeString(file, "{\"panelPosition\": \"TOP_RIGHT\", \"token\": \"account.secret\"}");

        ModConfig config = ModConfig.load(file);
        config.save();

        assertEquals(new PanelPosition(100, 0), config.panel());
        assertEquals("account.secret", config.pairedToken());
        String saved = Files.readString(file, StandardCharsets.UTF_8);
        assertFalse(saved.contains("panelPosition"), saved);
        assertEquals(new PanelPosition(100, 0), ModConfig.load(file).panel());
    }

    @Test
    void keepsThePanelOnTheScreen(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("pvctrades.json");
        Files.writeString(file, "{\"panelX\": 250, \"panelY\": -3}");

        assertEquals(new PanelPosition(100, 0), ModConfig.load(file).panel());
        assertEquals(
                PanelPosition.DEFAULT,
                ModConfig.load(dir.resolve("missing.json")).panel());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://pvc-sync.minecraft-works.workers.dev/",
                "HTTPS://example.org",
                "http://localhost:8787/",
                "http://127.0.0.1:9/",
                "http://[::1]:8787",
                "http://LOCALHOST/"
            })
    void allowsHttpsAndPlainHttpOnlyToThisComputer(String url) {
        assertTrue(ModConfig.isAllowedUrl(url), url);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "http://pvc-sync.minecraft-works.workers.dev/",
                "http://localhost.example.org/",
                "http://127.0.0.2/",
                "ws://localhost/",
                "file:///etc/passwd",
                "https:///no-host",
                "pvc-sync.minecraft-works.workers.dev",
                "https://bad host/"
            })
    void refusesEveryOtherUrl(String url) {
        assertFalse(ModConfig.isAllowedUrl(url), url);
    }

    @Test
    void readsAnUrlNotAllowedAsTheDefault(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("pvctrades.json");
        Files.writeString(
                file, "{\"syncUrl\": \"http://pvc-sync.example.org/\", \"historyUrl\": \" http://localhost:8788/ \"}");

        ModConfig config = ModConfig.load(file);

        assertEquals(new ModConfig().syncUrl, config.syncUrl);
        assertEquals("http://localhost:8788/", config.historyUrl);
    }

    @Test
    void marksEachKindOfAdminShopByItsOwnSettingsAndTheMainSwitch(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("pvctrades.json");
        Files.writeString(
                file, "{\"adminEmpty\": false, \"adminTradesDistance\": 512, \"adminSpottedDistance\": 5000}");

        ModConfig config = ModConfig.load(file);

        assertTrue(config.adminShown(FoundShops.Kind.TRADES));
        assertFalse(config.adminShown(FoundShops.Kind.NO_OFFERS));
        assertEquals(512, config.adminDistance(FoundShops.Kind.TRADES));
        // Out of range: the default
        assertEquals(new ModConfig().adminSpottedDistance, config.adminDistance(FoundShops.Kind.SPOTTED));
        config.adminShops = false;
        assertFalse(config.adminShown(FoundShops.Kind.TRADES));
    }

    @Test
    void savesTheConfigReadableByItsOwnerOnly(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("pvctrades.json");
        ModConfig config = ModConfig.load(file);
        config.token = "account.secret";
        config.save();

        PosixFileAttributeView view = Files.getFileAttributeView(file, PosixFileAttributeView.class);
        if (view == null) {
            abort("no POSIX permissions on this file system");
            return;
        }
        assertEquals(
                PosixFilePermissions.fromString("rw-------"),
                view.readAttributes().permissions());
    }

    @Test
    void restrictsPermissionsOnlyWhereTheFileSystemHasThem() throws IOException {
        assertFalse(ModConfig.restrictToOwner(null));

        PermissionsView view = new PermissionsView();
        assertTrue(ModConfig.restrictToOwner(view));
        assertEquals(PosixFilePermissions.fromString("rw-------"), view.permissions);
    }

    /** POSIX attributes that only keep the permissions set. */
    private static final class PermissionsView implements PosixFileAttributeView {
        private @Nullable Set<PosixFilePermission> permissions;

        @Override
        public String name() {
            return "posix";
        }

        @Override
        public PosixFileAttributes readAttributes() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setPermissions(Set<PosixFilePermission> perms) {
            permissions = Set.copyOf(perms);
        }

        @Override
        public void setGroup(GroupPrincipal group) {
            throw new UnsupportedOperationException();
        }

        @Override
        public UserPrincipal getOwner() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setOwner(UserPrincipal owner) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setTimes(
                @Nullable FileTime lastModifiedTime, @Nullable FileTime lastAccessTime, @Nullable FileTime createTime) {
            throw new UnsupportedOperationException();
        }
    }
}
