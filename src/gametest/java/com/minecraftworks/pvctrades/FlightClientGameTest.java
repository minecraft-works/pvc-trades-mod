package com.minecraftworks.pvctrades;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.perf.WorkTimings;
import com.minecraftworks.pvctrades.route.Position;

/**
 * The mod's own work while the player flies fast (an elytra, ~30 blocks a second) through a crowded market
 * ({@link FlightMarket}): walls of framed map art, maps on item displays, thousands of listed shops, a cart of many
 * stops, a web page watching, and a cache of thousands of pictures. Each tick's and frame's work is timed
 * ({@link WorkTimings}) on a first flight, when the market's map art is new, and on a second, when it is known; the run
 * fails when it is over {@link Budget}. The numbers are in the log ("Flight timings").
 */
@SuppressWarnings("UnstableApiUsage")
public final class FlightClientGameTest implements FabricClientGameTest {
    /** A tick's movement: an elytra's ~30 blocks a second. */
    private static final double SPEED = 1.5;

    private static final double NANOS_PER_MS = 1e6;
    /** Before {@link #SCALE}, which may warn. */
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades-gametest");

    /**
     * The most the mod's work may take on the client thread, milliseconds: a frame at 60 fps has 16.7 ms for everything.
     * Measured on a busy 16-thread desktop (the numbers are wall time: a busy machine adds to them), after the fixes of
     * this test's first version: known map art ticks p50 0.35, p99 3.9, max 10 (before: 0.67, 5.5, 31: saving a large
     * cache on the client thread); new map art p99 12, max 21 (before: 22, 29); frames p99 1.0-1.6, max 1.5-3.8. Twice
     * that and more, for slower machines. The times are wall time without the collectors' pauses ({@link WorkTimings});
     * a single slow sample (the machine busy elsewhere) only meets the max, a safety net for hitches of a tenth of a
     * second. {@link #SCALE} multiplies every time (CI's runners, 4 vCPUs drawing in software, run with 2). What a usual
     * tick and frame allocate (kB) doesn't depend on the machine: ticks p50 9 (before: 30), frames 17-21 (before: 75-88:
     * the route panel laid out again every frame).
     */
    record Budget(
            double tickP50,
            double tickP99,
            double tickMax,
            double frameP99,
            double frameMax,
            double tickKbP50,
            double frameKbP50) {}

    /** The first flight: the market's pictures are new (hashed, saved, their walls and names looked for). */
    static final Budget NEW_MAP_ART = new Budget(1.5, 25, 200, 4, 100, 16, 40);
    /** The second flight: nothing new, what flying around a known part of the server costs. */
    static final Budget KNOWN_MAP_ART = new Budget(1, 8, 100, 3, 100, 16, 40);

    /** The system property that multiplies the time budgets, e.g. 2 for a slow machine; 1 when unset or not a number. */
    static final String SCALE_PROPERTY = "pvctrades.timingScale";

    static final double SCALE = scale(System.getProperty(SCALE_PROPERTY));

    private static final double BYTES_PER_KB = 1024;

    @Override
    public void runTest(ClientGameTestContext context) {
        GameTestWorld.run(context, "flight", FlightClientGameTest::flight);
    }

    private static void flight(GameTestWorld world) {
        ClientGameTestContext context = world.context();
        PvcTradesClient.Running mod = world.mod();
        Position start = world.position();
        int x = (int) Math.floor(start.x());
        int y = (int) Math.floor(start.y());
        int z = (int) Math.floor(start.z());
        int frames = FlightMarket.build(world, x, y, z);
        List<Position> shops = FlightMarket.shops(x, y, z);
        List<Position> stops = FlightMarket.stops(x, y, z);
        context.runOnClient(client -> {
            mod.deals().accept(ShopDeals.parse(GameTestDocuments.manyShopDeals(shops)));
            mod.controller().message(GameTestDocuments.routeWelcome(stops));
        });
        context.waitFor(client -> mod.mapArt().cache() != null);
        int kept = context.computeOnClient(client ->
                FlightMarket.fillCache(Objects.requireNonNull(mod.mapArt().cache())));
        world.clearChat();
        context.waitTicks(20);
        world.singleplayer().getClientWorld().waitForChunksRender();
        if (context.computeOnClient(client -> mod.controller().route().size()) != FlightMarket.STOPS) {
            throw new AssertionError("The cart's route is not planned");
        }

        List<String> over = new ArrayList<>();
        String first = fly(world, start, "first flight, new map art", NEW_MAP_ART, over);
        int collected = context.computeOnClient(client -> {
            MapArtCache cache = Objects.requireNonNull(mod.mapArt().cache());
            return cache.pictures().size() - kept;
        });
        String again = fly(world, start, "second flight, map art known", KNOWN_MAP_ART, over);
        context.runOnClient(client -> mod.timings().reset());
        LOG.info(
                "Flight timings ({} framed maps, {} collected, {} displays, {} shops, {} stops; budgets × {}):\n{}\n{}",
                frames,
                collected,
                FlightMarket.DISPLAYS,
                FlightMarket.SHOPS,
                FlightMarket.STOPS,
                SCALE,
                first,
                again);
        if (collected < frames) {
            throw new AssertionError("Only " + collected + " of the " + frames + " framed maps were collected");
        }
        if (!over.isEmpty()) {
            throw new AssertionError(
                    "The mod's work is over budget: " + String.join("; ", over) + "\n" + first + "\n" + again);
        }
    }

    /**
     * Flies east and back at {@link #SPEED}, timing the mod's work; the second flight takes a screenshot on its way.
     *
     * @param over gets what was over budget
     * @return the timings' report
     */
    private static String fly(GameTestWorld world, Position start, String name, Budget budget, List<String> over) {
        ClientGameTestContext context = world.context();
        PvcTradesClient.Running mod = world.mod();
        context.runOnClient(client -> {
            mod.timings().reset();
            mod.timings().enable();
        });
        double x = Math.floor(start.x()) + 0.5;
        double y = Math.floor(start.y()) + FlightMarket.ALTITUDE;
        double z = Math.floor(start.z()) + 0.5;
        int legTicks = (int) Math.ceil(FlightMarket.LENGTH / SPEED);
        for (int tick = 0; tick <= 2 * legTicks; tick++) {
            boolean back = tick > legTicks;
            double along = back ? (2 * legTicks - tick) * SPEED : tick * SPEED;
            world.teleport(x + along, y, z, back ? 90 : -90, 0);
            context.waitTick();
            if (budget.equals(KNOWN_MAP_ART) && tick == legTicks / 2) {
                context.takeScreenshot("pvctrades-flight");
            }
        }
        String report = context.computeOnClient(client -> mod.timings().report());
        String failure = context.computeOnClient(client -> overBudget(mod.timings(), budget));
        if (failure != null) {
            over.add(name + ": " + failure);
        }
        return name + ": " + report;
    }

    /** What is over the budget, {@code null} for nothing. */
    private static @Nullable String overBudget(WorkTimings timings, Budget budget) {
        List<String> over = new ArrayList<>();
        WorkTimings.Summary ticks = timings.summary(WorkTimings.Group.TICK);
        WorkTimings.Summary frames = timings.summary(WorkTimings.Group.FRAME);
        check(over, "tick p50", ticks.p50(), budget.tickP50());
        check(over, "tick p99", ticks.p99(), budget.tickP99());
        check(over, "tick max", ticks.max(), budget.tickMax());
        check(over, "frame p99", frames.p99(), budget.frameP99());
        check(over, "frame max", frames.max(), budget.frameMax());
        double tickKb = timings.allocated(WorkTimings.Group.TICK).p50() / BYTES_PER_KB;
        double frameKb = timings.allocated(WorkTimings.Group.FRAME).p50() / BYTES_PER_KB;
        if (tickKb > budget.tickKbP50()) {
            over.add(String.format(Locale.ROOT, "tick allocated p50 %.1f kB > %.1f kB", tickKb, budget.tickKbP50()));
        }
        if (frameKb > budget.frameKbP50()) {
            over.add(String.format(Locale.ROOT, "frame allocated p50 %.1f kB > %.1f kB", frameKb, budget.frameKbP50()));
        }
        return over.isEmpty() ? null : String.join(", ", over);
    }

    private static void check(List<String> over, String what, long nanos, double budgetMs) {
        double allowed = budgetMs * SCALE;
        if (nanos / NANOS_PER_MS > allowed) {
            over.add(String.format(Locale.ROOT, "%s %.2f ms > %.2f ms", what, nanos / NANOS_PER_MS, allowed));
        }
    }

    private static double scale(@Nullable String property) {
        if (property == null) {
            return 1;
        }
        try {
            double scale = Double.parseDouble(property);
            if (scale > 0 && Double.isFinite(scale)) {
                return scale;
            }
        } catch (NumberFormatException e) {
            // Falls through to the warning
        }
        LOG.warn("-D{}={} is not a positive number: the time budgets are not scaled", SCALE_PROPERTY, property);
        return 1;
    }
}
