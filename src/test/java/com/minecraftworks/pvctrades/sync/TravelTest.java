package com.minecraftworks.pvctrades.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Examples;

class TravelTest {
    @Test
    void theWireNameIsTheProtocolsAsTheExampleWritesIt() {
        assertEquals(Examples.json("client-presence-travel").get("travel").getAsString(), Travel.ELYTRA.id());
    }

    @Test
    void everyModeHasItsOwnLowerCaseWireName() {
        Set<String> ids = Arrays.stream(Travel.values()).map(Travel::id).collect(Collectors.toSet());

        assertEquals(Travel.values().length, ids.size());
        for (String id : ids) {
            assertTrue(id.matches("[a-z]+"), id);
        }
    }
}
