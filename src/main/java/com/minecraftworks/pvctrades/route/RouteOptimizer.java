package com.minecraftworks.pvctrades.route;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import org.jspecify.annotations.Nullable;

/**
 * The shortest order to visit places in: an exact port of the website's {@code computeOptimalOrder}
 * ({@code src/routing/route-optimizer.ts}, nearest neighbour then 2-opt on the open path after the first stop, which
 * is always the nearest: ADR-004, ADR-050), so the mod and the
 * website pick the same next stop from the same places. Keep it in step with that file: the same distances, the same
 * tie-breaks (on equal distance the earlier place wins), the same swap rule.
 */
public final class RouteOptimizer {
    /** A 2-opt swap must shorten the path by more than this. */
    private static final double SWAP_EPSILON = 0.001;

    private static final double NETHER_SCALE = 8;
    /** The website's origin when none is given: 0, 0 in the overworld. */
    private static final Position SPAWN = new Position(0, 0, 0, Position.OVERWORLD);

    private RouteOptimizer() {}

    /**
     * The order to visit the places in, from an origin: indices into {@code points}.
     *
     * @param origin where the route starts; {@code null} for 0, 0 in the overworld, as on the website
     */
    public static List<Integer> optimalOrder(List<Position> points, @Nullable Position origin) {
        if (points.isEmpty()) {
            return List.of();
        }
        if (points.size() == 1) {
            return List.of(0);
        }
        double[][] matrix = distances(points, origin == null ? SPAWN : origin);
        List<Integer> order = nearestNeighbour(points.size(), matrix);
        twoOpt(order, matrix);
        return Collections.unmodifiableList(order);
    }

    /**
     * The website's {@code calculateRouteDistance}: horizontal distance in overworld blocks, a point in a world whose
     * name contains "nether" multiplied by 8 first; y is ignored.
     */
    public static double distance(Position a, Position b) {
        double ax = a.x();
        double az = a.z();
        if (isNether(a.world())) {
            ax *= NETHER_SCALE;
            az *= NETHER_SCALE;
        }
        double bx = b.x();
        double bz = b.z();
        if (isNether(b.world())) {
            bx *= NETHER_SCALE;
            bz *= NETHER_SCALE;
        }
        return hypot(ax - bx, az - bz);
    }

    /**
     * {@code Math.hypot} of two numbers as V8 (Chrome, Node) works it out, to the last bit: Java's {@code Math.hypot}
     * and the plain square root round differently about a third of the time, which can break a tie the other way.
     */
    static double hypot(double a, double b) {
        double x = Math.abs(a);
        double y = Math.abs(b);
        double max = Math.max(x, y);
        if (max == 0) {
            return 0;
        }
        // Kahan summation of the squares normalised to the largest, in argument order
        double sum = 0;
        double compensation = 0;
        for (double value : new double[] {x, y}) {
            double n = value / max;
            double summand = n * n - compensation;
            double preliminary = sum + summand;
            compensation = (preliminary - sum) - summand;
            sum = preliminary;
        }
        return Math.sqrt(sum) * max;
    }

    private static boolean isNether(String world) {
        return world.toLowerCase(Locale.ROOT).contains("nether");
    }

    /** Index 0 is the origin, 1–n the points. */
    private static double[][] distances(List<Position> points, Position origin) {
        int n = points.size() + 1;
        double[][] matrix = new double[n][n];
        for (int i = 0; i < points.size(); i++) {
            double fromOrigin = distance(origin, points.get(i));
            matrix[0][i + 1] = fromOrigin;
            matrix[i + 1][0] = fromOrigin;
        }
        for (int i = 0; i < points.size(); i++) {
            for (int j = i + 1; j < points.size(); j++) {
                double between = distance(points.get(i), points.get(j));
                matrix[i + 1][j + 1] = between;
                matrix[j + 1][i + 1] = between;
            }
        }
        return matrix;
    }

    /** From the origin, each time the nearest place not visited; on a tie the earlier one. */
    private static List<Integer> nearestNeighbour(int count, double[][] matrix) {
        List<Integer> order = new ArrayList<>(count);
        boolean[] visited = new boolean[count];
        int current = 0;
        while (order.size() < count) {
            int nearest = -1;
            double nearestDistance = Double.POSITIVE_INFINITY;
            for (int i = 0; i < count; i++) {
                if (!visited[i] && matrix[current][i + 1] < nearestDistance) {
                    nearestDistance = matrix[current][i + 1];
                    nearest = i;
                }
            }
            if (nearest == -1) {
                // Only with distances that are not numbers (no finite place gives one): the first one left
                nearest = firstUnvisited(visited);
            }
            order.add(nearest);
            visited[nearest] = true;
            current = nearest + 1;
        }
        return order;
    }

    private static int firstUnvisited(boolean[] visited) {
        for (int i = 0; i < visited.length; i++) {
            if (!visited[i]) {
                return i;
            }
        }
        throw new IllegalStateException("Every place is visited");
    }

    /**
     * Passes of 2-opt on the open path (no way back to the start) until one swaps nothing. The first stop stays: it is
     * the nearest (nearest neighbour), and moving it would send a player near a shop to a stop far away (ADR-050).
     */
    private static void twoOpt(List<Integer> order, double[][] matrix) {
        if (order.size() < 4) {
            return;
        }
        boolean improved = true;
        while (improved) {
            improved = false;
            for (int start = 1; start < order.size() - 1; start++) {
                for (int end = start + 2; end < order.size(); end++) {
                    if (shouldSwap(order, start, end, matrix)) {
                        Collections.reverse(order.subList(start, end + 1));
                        improved = true;
                    }
                }
            }
        }
    }

    private static boolean shouldSwap(List<Integer> order, int start, int end, double[][] matrix) {
        int previous = start == 0 ? 0 : order.get(start - 1) + 1;
        int first = order.get(start) + 1;
        int last = order.get(end) + 1;
        int next = end == order.size() - 1 ? -1 : order.get(end + 1) + 1;
        double currentCost = matrix[previous][first];
        double newCost = matrix[previous][last];
        if (next != -1) {
            currentCost += matrix[last][next];
            newCost += matrix[first][next];
        }
        return newCost < currentCost - SWAP_EPSILON;
    }
}
