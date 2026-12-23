package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minecraftworks.pvctrades.route.Position;

/**
 * Finds the larger pictures of a {@link MapArtCache}: walls among the frames remembered around the player and those
 * whose picture is still coming, and the pictures' names. Seams need the pictures' colours, which come through a
 * {@link ColorBatch}: when some had to be read first, the look is made again once they came. Used on the client
 * thread.
 */
public final class MapArtWalls {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    /** Walls are looked for among the frames remembered this close to the player (blocks, on each axis). */
    public static final double WALL_RADIUS = 96;
    /** Walls are looked for at least this often, in case a picture was forgotten. */
    static final long WALLS_EVERY_MS = 10_000;

    private final MapArtCache cache;
    private final PieceDetector detector;
    private final ColorBatch colors;
    /** The frame memory's revision the walls were last found at. */
    private long wallsRevision = -1;

    private long wallsAt = Long.MIN_VALUE;
    /** Whether the cache's larger pictures were checked against the seam rules since it was opened. */
    private boolean piecesCleaned;
    /** Whether that and the names' first look are done. */
    private boolean piecesChecked;
    /** Whether the names are to be read again: a look at them missed pictures. */
    private boolean namesDue;

    /** @param rgb a colour index's colour, {@code 0xRRGGBB}: the game's map palette */
    public MapArtWalls(MapArtCache cache, IntUnaryOperator rgb, ColorBatch colors) {
        this.cache = cache;
        this.colors = colors;
        this.detector = new PieceDetector(rgb, colors);
    }

    /**
     * Keeps the larger pictures found now: on the walls around the player (only when the frames changed, or now and
     * then), and by the pictures' names when new ones came.
     *
     * @param player where the player is
     * @param waiting the frames whose map's picture hasn't come yet: their walls wait for them
     * @param framesSeen whether every frame around was looked at since the last call: only then are walls looked for
     * @param added the hashes of the pictures new to the cache: the names are read again when one's name says where it
     *     goes ({@link NameHints}; reading every picture's name at each look with new pictures was most of its work),
     *     or one's named since the last look ({@link MapArtCache#takeRenamed})
     * @return the keys of the larger pictures new to the cache
     */
    public List<String> find(
            Position player,
            List<PieceDetector.Frame> waiting,
            boolean framesSeen,
            Collection<String> added,
            long now) {
        checkPieces(now);
        List<String> found = new ArrayList<>();
        if (framesSeen) {
            found.addAll(walls(player, waiting, now));
        }
        // A picture named since says where it goes as a new one does (first seen unnamed, then with its name)
        boolean renamed = anyHint(cache.takeRenamed());
        if (namesDue || renamed || anyHint(added)) {
            List<String> made = names(now);
            namesDue = made == null;
            if (made != null) {
                found.addAll(made);
            }
        }
        return found;
    }

    /**
     * Once after opening: drops the larger pictures not sent whose maps don't go together under the seam rules (found
     * by an earlier version), and the parts of others (the one full scan: later pieces are looked at as they come);
     * then keeps those the names make (no notice for those). The names are tried again at the next look while
     * pictures had to be read; the scan isn't.
     */
    private void checkPieces(long now) {
        if (piecesChecked) {
            return;
        }
        if (!piecesCleaned) {
            Set<String> apart = detect(this::fallenApart);
            if (apart == null) {
                return;
            }
            int dropped = cache.dropPieces(piece -> apart.contains(piece.key()), now);
            dropped += cache.dropSubPieces(now);
            if (dropped > 0) {
                LOG.info("Dropped {} larger map art pictures whose maps don't go together", dropped);
            }
            piecesCleaned = true;
        }
        piecesChecked = names(now) != null;
    }

    private Set<String> fallenApart() {
        Set<String> apart = new HashSet<>();
        for (Piece piece : cache.pieces()) {
            if (piece.state() == Picture.State.NEW
                    && piece.source() == Piece.Source.FRAME
                    && !detector.holdsTogether(
                            piece.layout(),
                            hash -> {
                                Picture picture = cache.picture(hash);
                                return picture == null ? null : picture.mapId();
                            },
                            hash -> {
                                Picture picture = cache.picture(hash);
                                return picture == null ? "" : picture.name();
                            })) {
                apart.add(piece.key());
            }
        }
        return apart;
    }

    private List<String> walls(Position player, List<PieceDetector.Frame> waiting, long now) {
        long revision = cache.frames().revision();
        if (revision == wallsRevision && waiting.isEmpty() && now - wallsAt < WALLS_EVERY_MS) {
            return List.of();
        }
        List<PieceDetector.Frame> frames = new ArrayList<>(waiting);
        for (FrameMemory.Frame frame :
                cache.frames().near(player.world(), player.x(), player.y(), player.z(), WALL_RADIUS)) {
            PieceDetector.Frame known = frame.toDetector();
            String hash = known.hash();
            frames.add(hash != null && cache.isForgotten(hash) ? withoutMap(known) : known);
        }
        List<PieceDetector.Found> walls = detect(() -> detector.find(frames));
        if (walls == null) {
            // Looked for again at the next look, with the pictures read by then
            return List.of();
        }
        wallsRevision = revision;
        wallsAt = now;
        List<String> kept = new ArrayList<>();
        for (PieceDetector.Found found : walls) {
            if (cache.seePiece(found, player.world(), now)) {
                kept.add(found.layout().key());
            }
        }
        return kept;
    }

    /**
     * Keeps the larger pictures the collected pictures' names make ("Napoleon 1_0", "BIF Logo TR").
     *
     * @return the keys of those new to the cache, {@code null} when pictures had to be read first
     */
    private @Nullable List<String> names(long now) {
        List<NamePieces.Found> named = detect(() -> NamePieces.find(cache.pictures(), detector));
        if (named == null) {
            return null;
        }
        List<String> made = new ArrayList<>();
        for (NamePieces.Found found : named) {
            if (cache.seeNamePiece(found, now)) {
                made.add(found.layout().key());
            }
        }
        return made;
    }

    /** Whether one of these pictures' names says where it goes in a larger picture. */
    private boolean anyHint(Collection<String> hashes) {
        for (String hash : hashes) {
            Picture picture = cache.picture(hash);
            if (picture != null && NameHints.of(picture.name()) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Runs work on the pictures' colours and seams: its result, or {@code null} when it missed pictures (read for the
     * next try) or had to leave seams out (worked out at the next try: a tick does only so many).
     */
    private <T> @Nullable T detect(Supplier<T> work) {
        detector.startRun();
        T result;
        try {
            result = colors.run(work);
        } catch (RuntimeException e) {
            detector.endRun();
            throw e;
        }
        return detector.endRun() ? result : null;
    }

    /** A frame whose picture was forgotten: no map, for the walls. */
    private static PieceDetector.Frame withoutMap(PieceDetector.Frame frame) {
        return new PieceDetector.Frame(
                frame.x(),
                frame.y(),
                frame.z(),
                frame.facing(),
                null,
                false,
                frame.rotation(),
                frame.name(),
                frame.mapId());
    }
}
