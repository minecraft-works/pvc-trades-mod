package com.minecraftworks.pvctrades.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;

import org.junit.jupiter.api.Test;

class SyncConnectionTest {
    private static final String TOKEN = "q0Zp8ZzW3x7yJmQ3kH1aBw.VVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVV";

    @Test
    void theSocketAddressCarriesOnlyTheAccountId() {
        assertEquals(
                URI.create("wss://pvc-sync.minecraft-works.workers.dev/ws?a=q0Zp8ZzW3x7yJmQ3kH1aBw"),
                SyncConnection.socketUri(URI.create("https://pvc-sync.minecraft-works.workers.dev/"), TOKEN));
    }

    @Test
    void theSocketAddressIsBelowASyncUrlWithAPath() {
        assertEquals(
                URI.create("ws://localhost:5173/pvc-trades/api/sync/ws?a=q0Zp8ZzW3x7yJmQ3kH1aBw"),
                SyncConnection.socketUri(URI.create("http://localhost:5173/pvc-trades/api/sync"), TOKEN));
    }
}
