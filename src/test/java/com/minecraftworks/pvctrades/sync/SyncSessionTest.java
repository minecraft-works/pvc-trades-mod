package com.minecraftworks.pvctrades.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;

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
        assertEquals(43, parse(session.hello("t.s")).get("since").getAsLong());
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

        JsonObject sent = parse(session.change(entries).orElseThrow());

        assertEquals(example.get("ops"), sent.get("ops"));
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
    void watchersAreCounted() {
        session.receive(Examples.text("server-welcome"));
        assertEquals(1, session.watchers());
        session.receive(Examples.text("server-watchers"));
        assertEquals(Examples.json("server-watchers").get("count").getAsInt(), session.watchers());
        session.disconnected();
        assertEquals(0, session.watchers());
        assertFalse(session.isReady());
    }
}
