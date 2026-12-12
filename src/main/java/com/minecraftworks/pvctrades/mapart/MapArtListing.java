package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;

/**
 * The rows of the map art list, newest first, following the website (ADR-049 §11 in the web repository): the larger
 * pictures the website shows with any map collected here, as the website lays them out; the mod's own larger
 * pictures the website hasn't replaced or removed; and every picture that is no map of a larger picture listed.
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
        /** Sent and published, but the website shows its maps in a piece laid out by hand there, which wins. */
        COVERED("part of a larger picture"),
        /** Sent and published, but removed on the website. */
        REMOVED("removed on site"),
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
     * @param site a larger picture as the website shows it
     * @param name its name, empty for none
     * @param layout a larger picture's frames; a picture alone is one cell
     * @param seen where it was seen, {@code null} when not known (a website's larger picture nobody placed)
     * @param link a picture's link to a shop's item, {@code null} for none (and for larger pictures)
     * @param sentAt when it was last sent, 0 when not known
     * @param coveredBy a larger picture's: the name of the website's piece that holds its maps, {@code null} for none
     * @param removed a larger picture removed on the website
     */
    public record Row(
            String id,
            boolean piece,
            boolean site,
            String name,
            Piece.Layout layout,
            Picture.State state,
            Picture.@Nullable Seen seen,
            long firstSeen,
            long lastSeen,
            @Nullable Link link,
            long sentAt,
            @Nullable String coveredBy,
            boolean removed) {
        /** e.g. "2×2" for a larger picture, empty for a picture. */
        public String size() {
            return piece ? layout.width() + "×" + layout.height() : "";
        }

        /** Its status, from its state and the send queue. */
        public Status status(Predicate<String> queued, Function<String, @Nullable String> failure) {
            if (site) {
                return Status.ON_SITE;
            }
            if (failure.apply(id) != null) {
                return Status.FAILED;
            }
            if (queued.test(id)) {
                return Status.SENDING;
            }
            if (coveredBy != null) {
                return Status.COVERED;
            }
            if (removed) {
                return Status.REMOVED;
            }
            return switch (state) {
                case ON_SITE -> Status.ON_SITE;
                case SENT -> Status.SENT;
                case PENDING -> Status.WAITING;
                default -> Status.NEW;
            };
        }

        /**
         * The status as the list says it: "part of Chess" for a covered piece, "sent · shows soon" for what was sent
         * less than {@link MapArtCache#ON_SITE_WITHIN_MS} ago (the website's index is cached), else its label.
         */
        public String statusText(Status status, long now) {
            String cover = coveredBy;
            if (status == Status.COVERED && cover != null) {
                return "part of " + cover;
            }
            if (status == Status.SENT && sentAt != 0 && now - sentAt < MapArtCache.ON_SITE_WITHIN_MS) {
                return "sent · shows soon";
            }
            return status.label();
        }
    }

    /**
     * The rows, newest first.
     *
     * @param index the website's index, {@code null} before it was fetched
     */
    public static List<Row> rows(MapArtCache cache, @Nullable MapArtIndex index) {
        Map<String, MapArtIndex.SitePiece> site = index == null ? Map.of() : index.pieces();
        Map<String, Piece> mine = new LinkedHashMap<>();
        for (Piece piece : cache.pieces()) {
            mine.put(piece.key(), piece);
        }
        Set<String> collected = new HashSet<>();
        for (Picture picture : cache.pictures()) {
            collected.add(picture.hash());
        }
        List<Row> rows = new ArrayList<>();
        Set<String> onSite = new HashSet<>();
        Set<String> listed = new HashSet<>();
        for (MapArtIndex.SitePiece shown : site.values()) {
            Set<String> maps = shown.layout().hashes();
            onSite.addAll(maps);
            Piece own = mine.get(shown.key());
            if (own == null && Collections.disjoint(maps, collected)) {
                continue;
            }
            listed.addAll(maps);
            rows.add(new Row(
                    shown.key(),
                    true,
                    true,
                    shown.name(),
                    shown.layout(),
                    Picture.State.ON_SITE,
                    own == null ? shown.seen() : own.seen(),
                    own == null ? shown.at() : own.firstSeen(),
                    own == null ? shown.at() : own.lastSeen(),
                    null,
                    0,
                    null,
                    false));
        }
        for (Piece piece : mine.values()) {
            Set<String> maps = piece.layout().hashes();
            boolean settled = piece.isSettledOnSite();
            // Shown above as the website has it, or (not sent yet) its maps there in another
            if (site.containsKey(piece.key()) || (!settled && !Collections.disjoint(maps, onSite))) {
                continue;
            }
            // Covered or removed there: its maps are listed as the website shows them, on their own or in its piece
            if (!settled) {
                listed.addAll(maps);
            }
            rows.add(new Row(
                    piece.key(),
                    true,
                    false,
                    piece.name(),
                    piece.layout(),
                    piece.state(),
                    piece.seen(),
                    piece.firstSeen(),
                    piece.lastSeen(),
                    null,
                    piece.sentAt(),
                    piece.coveredBy(),
                    piece.isRemovedOnSite()));
        }
        for (Picture picture : cache.pictures()) {
            if (!listed.contains(picture.hash())) {
                rows.add(new Row(
                        picture.hash(),
                        false,
                        false,
                        picture.name(),
                        new Piece.Layout(1, 1, List.of(new Piece.Cell(picture.hash(), 0))),
                        picture.state(),
                        picture.seen(),
                        picture.firstSeen(),
                        picture.lastSeen(),
                        picture.link(),
                        picture.sentAt(),
                        null,
                        false));
            }
        }
        rows.sort(Comparator.comparingLong(Row::firstSeen).reversed());
        return rows;
    }

    /**
     * The rows whose name or status (its label, or as the list says it) has the words searched for (any case); all
     * for an empty search.
     *
     * @param status a row's status
     */
    public static List<Row> search(List<Row> rows, String query, Function<Row, Status> status, long now) {
        String wanted = query.strip().toLowerCase(Locale.ROOT);
        if (wanted.isEmpty()) {
            return rows;
        }
        return rows.stream()
                .filter(row -> {
                    Status of = status.apply(row);
                    return row.name().toLowerCase(Locale.ROOT).contains(wanted)
                            || of.label().contains(wanted)
                            || row.statusText(of, now).toLowerCase(Locale.ROOT).contains(wanted);
                })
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
