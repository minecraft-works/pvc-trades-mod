package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;

/**
 * The rows of the map art list: every larger picture and every picture that is no map of one, newest first, with
 * what became of each.
 */
public final class MapArtListing {
    private MapArtListing() {}

    /** What became of a picture or larger picture. */
    public enum Status {
        /** The website shows it. */
        ON_SITE("on site"),
        /** Sent and published; not in the website's index (yet, or removed there). */
        SENT("sent"),
        /** Sent, waits for review: the site owner doesn't trust the account yet. */
        WAITING("waiting"),
        /** Waits to be sent, or is on its way. */
        SENDING("sending"),
        /** Could not be sent this session. */
        FAILED("failed"),
        /** Not sent: the game isn't paired, or it waits for the website's index. */
        NEW("new");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * A row.
     *
     * @param id a picture's hash or a larger picture's key
     * @param name its name, empty for none
     * @param layout a larger picture's frames; a picture alone is one cell
     * @param link a picture's link to a shop's item, {@code null} for none (and for larger pictures)
     */
    public record Row(
            String id,
            boolean piece,
            String name,
            Piece.Layout layout,
            Picture.State state,
            Picture.Seen seen,
            long firstSeen,
            long lastSeen,
            @Nullable Link link) {
        /** e.g. "2×2" for a larger picture, empty for a picture. */
        public String size() {
            return piece ? layout.width() + "×" + layout.height() : "";
        }

        /** Its status, from its state and the send queue. */
        public Status status(Predicate<String> queued, Function<String, @Nullable String> failure) {
            if (failure.apply(id) != null) {
                return Status.FAILED;
            }
            if (queued.test(id)) {
                return Status.SENDING;
            }
            return switch (state) {
                case ON_SITE -> Status.ON_SITE;
                case SENT -> Status.SENT;
                case PENDING -> Status.WAITING;
                default -> Status.NEW;
            };
        }
    }

    /** Every larger picture and every picture that is no map of one, newest first. */
    public static List<Row> rows(MapArtCache cache) {
        List<Row> rows = new ArrayList<>();
        for (Piece piece : cache.pieces()) {
            rows.add(new Row(
                    piece.key(),
                    true,
                    piece.name(),
                    piece.layout(),
                    piece.state(),
                    piece.seen(),
                    piece.firstSeen(),
                    piece.lastSeen(),
                    null));
        }
        Set<String> inPieces = cache.pieceHashes();
        for (Picture picture : cache.pictures()) {
            if (!inPieces.contains(picture.hash())) {
                rows.add(new Row(
                        picture.hash(),
                        false,
                        picture.name(),
                        new Piece.Layout(1, 1, List.of(new Piece.Cell(picture.hash(), 0))),
                        picture.state(),
                        picture.seen(),
                        picture.firstSeen(),
                        picture.lastSeen(),
                        picture.link()));
            }
        }
        rows.sort(Comparator.comparingLong(Row::firstSeen).reversed());
        return rows;
    }

    /**
     * The rows whose name or status has the words searched for (any case); all for an empty search.
     *
     * @param status a row's status
     */
    public static List<Row> search(List<Row> rows, String query, Function<Row, Status> status) {
        String wanted = query.strip().toLowerCase(Locale.ROOT);
        if (wanted.isEmpty()) {
            return rows;
        }
        return rows.stream()
                .filter(row -> row.name().toLowerCase(Locale.ROOT).contains(wanted)
                        || status.apply(row).label().contains(wanted))
                .toList();
    }

    /** How many rows have each status. */
    public static Map<Status, Integer> counts(List<Row> rows, Function<Row, Status> status) {
        Map<Status, Integer> counts = new EnumMap<>(Status.class);
        for (Row row : rows) {
            counts.merge(status.apply(row), 1, Integer::sum);
        }
        return counts;
    }

    /** e.g. "1234 pictures: 900 on site, 30 sending, 4 failed" */
    public static String summary(int total, Map<Status, Integer> counts) {
        List<String> parts = new ArrayList<>();
        for (Status status : Status.values()) {
            Integer count = counts.get(status);
            if (count != null && count > 0) {
                parts.add(count + " " + status.label());
            }
        }
        String pictures = total + (total == 1 ? " picture" : " pictures");
        return parts.isEmpty() ? pictures : pictures + ": " + String.join(", ", parts);
    }
}
