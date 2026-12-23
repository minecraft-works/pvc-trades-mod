package com.minecraftworks.pvctrades.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Contracts;
import com.minecraftworks.pvctrades.Examples;
import com.minecraftworks.pvctrades.route.RoutePlan;

class SyncSessionTest {
    private static final String ELYTRA = "100,64,200,overworld,Elytra,Diamond|1:32";
    private static final Entry COLLECT = new Entry("progress", ELYTRA, new JsonPrimitive(true));

    private final AtomicLong ids = new AtomicLong(6);
    private final SyncSession session = new SyncSession(ids::incrementAndGet);

    private static JsonObject parse(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static String welcome(long rev, boolean full, long... applied) {
        JsonObject welcome = Examples.json("server-welcome");
        welcome.addProperty("rev", rev);
        welcome.addProperty("full", full);
        welcome.add("applied", JsonParser.parseString(java.util.Arrays.toString(applied)));
        return welcome.toString();
    }

    @Test
    void helloCarriesTheLastRevisionSeen() {
        JsonObject first = parse(session.hello("q0Zp8ZzW3x7yJmQ3kH1aBw.secret"));
        JsonObject example = Examples.json("client-hello");
        assertEquals(example.get("type"), first.get("type"));
        assertEquals(example.get("v"), first.get("v"));
        assertFalse(first.has("since"));

        session.receive(Examples.text("server-welcome"));
        session.receive(Examples.text("server-changes"));
        String again = session.hello("t.s");
        assertEquals(43, parse(again).get("since").getAsLong());
        Contracts.assertValidClientMessage(again);
        Contracts.assertValidClientMessage(
                session.hello(Examples.json("client-hello").get("token").getAsString()));
    }

    @Test
    void speaksTheProtocolVersionOfTheContract() {
        assertEquals(Contracts.constants().get("SYNC_PROTOCOL_VERSION").getAsInt(), SyncSession.PROTOCOL_VERSION);
        // A hello of another version is what the server refuses: the mod never sends one
        JsonObject newer = Examples.json("client-hello-unsupported-version");
        assertNotEquals(
                newer.get("v").getAsInt(), parse(session.hello("t.s")).get("v").getAsInt());
    }

    @Test
    void skipsTheEntriesOfACollectionItDoesNotKnow() {
        SyncSession.Reaction reaction = session.receive(Examples.text("server-welcome-unknown-collection"));
        assertTrue(reaction.welcomed());
        assertTrue(session.collection("watchlist").containsKey("beacon"));
        assertTrue(session.collection("notes").isEmpty());

        session.receive(Examples.text("server-changes-unknown-collection"));
        assertTrue(session.collection("progress").containsKey(ELYTRA));
        assertTrue(session.collection("notes").isEmpty());
        // The message still counts: the next hello asks for what came after it
        assertEquals(45, parse(session.hello("t.s")).get("since").getAsLong());
    }

    @Test
    void keepsACollectionInTheServersOrderAChangedEntryLast() {
        JsonObject welcome = parse(welcome(1, true));
        welcome.add(
                "entries",
                JsonParser.parseString("[{\"c\":\"cart\",\"k\":\"b\",\"v\":1},{\"c\":\"cart\",\"k\":\"a\",\"v\":1},"
                        + "{\"c\":\"cart\",\"k\":\"c\",\"v\":1}]"));
        session.receive(welcome.toString());
        session.receive("{\"type\":\"changes\",\"rev\":2,\"entries\":[{\"c\":\"cart\",\"k\":\"b\",\"v\":2}]}");
        session.change(List.of(new Entry("cart", "a", new JsonPrimitive(3))));

        assertEquals(
                List.of("c", "b", "a"), List.copyOf(session.collection("cart").keySet()));
    }

    @Test
    void changesWaitForTheWelcomeAndSkipThoseAlreadyApplied() {
        assertEquals(Optional.empty(), session.change(List.of(COLLECT)));
        session.change(List.of(new Entry("cart", ELYTRA, null)));
        assertTrue(session.collection("progress").containsKey(ELYTRA));

        // Message 7 was applied before the connection dropped; 8 was not
        SyncSession.Reaction reaction = session.receive(welcome(42, false, 7));

        assertTrue(reaction.welcomed());
        assertEquals(1, reaction.replies().size());
        JsonObject ops = parse(reaction.replies().getFirst());
        assertEquals("ops", ops.get("type").getAsString());
        assertEquals(8, ops.get("id").getAsLong());
        JsonObject deletion = ops.getAsJsonArray("ops").get(0).getAsJsonObject();
        assertEquals("cart", deletion.get("c").getAsString());
        assertFalse(deletion.has("v"), "a deletion has no value");
        assertTrue(session.collection("progress").containsKey(ELYTRA), "the applied change stays");
    }

    @Test
    void opsMessagesHaveTheExampleShape() {
        session.receive(Examples.text("server-welcome"));
        JsonObject example = Examples.json("client-ops");
        List<Entry> entries = example.getAsJsonArray("ops").asList().stream()
                .map(op -> Entry.fromJson(op.getAsJsonObject()))
                .toList();

        String text = session.change(entries).orElseThrow();
        JsonObject sent = parse(text);

        assertEquals(example.get("ops"), sent.get("ops"));
        Contracts.assertValidClientMessage(text);
        Contracts.assertValidClientMessage(
                session.change(List.of(new Entry("cart", ELYTRA, null))).orElseThrow());
    }

    @Test
    void anAcknowledgedChangeStaysAndARefusedOneIsDropped() {
        session.receive(Examples.text("server-welcome"));
        session.change(List.of(COLLECT));
        session.receive("{\"type\":\"ack\",\"id\":7,\"rev\":44}");
        assertTrue(session.collection("progress").containsKey(ELYTRA));

        session.change(List.of(new Entry("progress", "other", new JsonPrimitive(true))));
        SyncSession.Reaction refused = session.receive("{\"type\":\"error\",\"code\":\"limit\",\"id\":8}");

        assertEquals("limit", refused.error());
        assertFalse(session.collection("progress").containsKey("other"));
    }

    @Test
    void theRoutePlanKeepsItsModeAndFixedStepsBothWays() {
        session.receive(Examples.text("server-welcome"));
        JsonObject changes = Examples.json("server-changes");
        JsonObject example = Examples.json("value-route");
        changes.add("entries", JsonParser.parseString("[" + example + "]"));
        session.receive(changes.toString());

        RoutePlan plan = RoutePlan.parse(session.collection("route").get("plan"));
        assertEquals(
                example.getAsJsonObject("v").get("mode").getAsString(),
                plan.mode().wire());
        assertEquals(example.getAsJsonObject("v").get("fixed").getAsInt(), plan.fixed());

        RoutePlan chain = new RoutePlan(plan.order(), 9, RoutePlan.Mode.STATIC, 1);
        JsonObject sent = parse(session.change(List.of(new Entry(
                        "route",
                        "plan",
                        chain.toJson(session.collection("route").get("plan")))))
                .orElseThrow());
        JsonObject value = sent.getAsJsonArray("ops").get(0).getAsJsonObject().getAsJsonObject("v");
        assertEquals("static", value.get("mode").getAsString());
        assertEquals(1, value.get("fixed").getAsInt());
        assertEquals(chain, RoutePlan.parse(session.collection("route").get("plan")));
    }

    @Test
    void theServersChangesAndDeletionsApply() {
        session.receive(Examples.text("server-changes"));
        assertTrue(session.collection("route").containsKey("plan"));

        session.receive("{\"type\":\"changes\",\"rev\":44,\"entries\":[{\"c\":\"route\",\"k\":\"plan\",\"v\":null}]}");
        assertFalse(session.collection("route").containsKey("plan"));
    }

    @Test
    void aFullWelcomeReplacesEverything() {
        session.receive(Examples.text("server-changes"));
        session.receive(welcome(50, true));
        assertFalse(session.collection("route").containsKey("plan"));
        assertTrue(session.collection("progress").containsKey(ELYTRA));
        assertNull(session.collection("watchlist").get("beacon"));
    }

    @Test
    void revokedAndUnknownMessages() {
        assertTrue(session.receive(Examples.text("server-revoked")).revoked());
        SyncSession.Reaction unknown = session.receive("{\"type\":\"something-new\",\"x\":1}");
        assertFalse(unknown.changed() || unknown.revoked() || unknown.welcomed());
        assertFalse(session.receive("not json").changed());
    }

    @Test
    void aNewerServersMessageTypeIsIgnored() {
        session.receive(Examples.text("server-welcome"));
        session.change(List.of(COLLECT));

        SyncSession.Reaction reaction = session.receive(Examples.text("server-unknown-type"));

        assertEquals(new SyncSession.Reaction(List.of(), false, false, false, null), reaction);
        assertTrue(session.isReady());
        assertTrue(session.collection("progress").containsKey(ELYTRA));
    }

    @Test
    void theAccountsDevicesChangingNeedsNothingOfTheMod() {
        session.receive(Examples.text("server-welcome"));
        session.receive(Examples.text("server-watchers"));
        session.change(List.of(COLLECT));
        String hello = session.hello("t.s");

        for (String example : List.of("server-devices", "server-devices-removed")) {
            assertEquals("devices", Examples.json(example).get("type").getAsString());
            assertEquals(SyncSession.Reaction.NONE, session.receive(Examples.text(example)), example);
        }

        assertTrue(session.isReady());
        assertEquals(Examples.json("server-watchers").get("count").getAsInt(), session.watchers());
        assertTrue(session.collection("progress").containsKey(ELYTRA));
        assertEquals(hello, session.hello("t.s"));
    }

    @Test
    void aNewerServersFieldIsIgnoredAndTheMessageRead() {
        session.receive(Examples.text("server-welcome"));
        session.change(List.of(COLLECT)); // message 7, the example's

        assertTrue(session.receive(Examples.text("server-unknown-field")).changed());

        // Acknowledged: its revision seen, nothing to send again on the next connection
        assertEquals(44, parse(session.hello("t.s")).get("since").getAsLong());
        assertEquals(List.of(), session.receive(welcome(45, false)).replies());
        assertTrue(session.collection("progress").containsKey(ELYTRA));
    }

    @Test
    void entriesOfACollectionThisVersionDoesntKnowAreIgnored() {
        session.receive(Examples.text("server-welcome"));
        JsonObject changes = Examples.json("server-changes");
        JsonArray entries = changes.getAsJsonArray("entries");
        entries.add(JsonParser.parseString("{\"c\":\"notes\",\"k\":\"n1\",\"v\":{\"text\":\"hi\"}}"));
        entries.add(JsonParser.parseString("{\"c\":7,\"k\":\"bad\",\"v\":1}"));
        entries.add(JsonParser.parseString("\"not an entry\""));

        assertTrue(session.receive(changes.toString()).changed());

        assertEquals(Map.of(), session.collection("notes"));
        assertTrue(session.collection("route").containsKey("plan"), "the known entries apply");
        JsonObject welcome = parse(welcome(60, true));
        welcome.add("entries", JsonParser.parseString("[{\"c\":\"notes\",\"k\":\"n2\",\"v\":1}]"));
        session.receive(welcome.toString());
        assertEquals(Map.of(), session.collection("notes"));
    }

    @Test
    void aKnownMessageWithFieldsItCantReadIsIgnored() {
        session.receive(Examples.text("server-welcome"));
        session.change(List.of(new Entry("progress", "pending", new JsonPrimitive(true))));

        for (String message : List.of(
                "{\"type\":\"ack\"}",
                "{\"type\":\"ack\",\"id\":\"7\"}",
                "{\"type\":\"welcome\",\"rev\":\"x\",\"full\":true}",
                "{\"type\":\"watchers\",\"count\":[]}",
                "{\"type\":{\"name\":\"ack\"}}",
                "[1,2]")) {
            assertEquals(new SyncSession.Reaction(List.of(), false, false, false, null), session.receive(message));
        }
        assertEquals(1, session.watchers());
        assertTrue(session.collection("progress").containsKey("pending"), "nothing applied or dropped");
        SyncSession.Reaction error = session.receive("{\"type\":\"error\",\"code\":3,\"id\":7}");
        assertEquals("unknown", error.error());
        assertFalse(session.collection("progress").containsKey("pending"), "refused");
    }

    @Test
    void knowsTheCollectionsOfTheContract() {
        assertEquals(Contracts.constants().getAsJsonObject("COLLECTION_LIMITS").keySet(), SyncSession.COLLECTIONS);
    }

    @Test
    void watchersAreCounted() {
        session.receive(Examples.text("server-welcome"));
        assertEquals(1, session.watchers());
        session.receive(Examples.text("server-watchers"));
        assertEquals(Examples.json("server-watchers").get("count").getAsInt(), session.watchers());
        session.disconnected();
        assertEquals(0, session.watchers());
        assertFalse(session.isReady());
    }

    @Test
    void aCollectionIsTheSameMapUntilAChange() {
        session.receive(welcome(1, true));
        Map<String, JsonElement> cart = session.collection("cart");
        assertSame(cart, session.collection("cart"), "read every tick: made once");

        session.change(List.of(COLLECT));
        Map<String, JsonElement> progress = session.collection("progress");
        assertTrue(progress.containsKey(ELYTRA));
        assertNotSame(cart, session.collection("cart"));
        assertThrows(UnsupportedOperationException.class, () -> progress.remove(ELYTRA));
    }
}
