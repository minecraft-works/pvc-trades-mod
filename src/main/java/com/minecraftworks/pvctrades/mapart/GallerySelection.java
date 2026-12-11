package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * Which tiles of the map art gallery are selected: a click selects one, Ctrl+click adds or removes one, Shift+click
 * the tiles from the last clicked one, in the order the filter shows them. It only holds tiles the filter shows. A
 * tile's id is a picture's hash or {@link #PIECE} and a larger picture's key.
 */
public final class GallerySelection {
    /** The id of a larger picture's tile starts with this. */
    public static final String PIECE = "piece:";

    private List<String> order = List.of();
    private final Set<String> selected = new LinkedHashSet<>();
    private @Nullable String anchor;

    /**
     * The tiles the gallery shows now, in its order.
     *
     * @param filterChanged another filter: the selection is cleared; else it keeps the tiles still shown
     */
    public void show(List<String> tiles, boolean filterChanged) {
        order = List.copyOf(tiles);
        if (filterChanged) {
            clear();
            return;
        }
        selected.retainAll(order);
        String last = anchor;
        if (last != null && !order.contains(last)) {
            anchor = selected.isEmpty() ? null : selected.iterator().next();
        }
    }

    /** A plain click: only this tile. */
    public void click(String id) {
        selected.clear();
        if (order.contains(id)) {
            selected.add(id);
            anchor = id;
        }
    }

    /** Ctrl+click: this tile in or out. */
    public void toggle(String id) {
        if (!order.contains(id)) {
            return;
        }
        if (!selected.remove(id)) {
            selected.add(id);
        }
        anchor = id;
    }

    /** Shift+click: the tiles from the last clicked one to this one; a plain click when none was clicked. */
    public void range(String id) {
        String from = anchor;
        int start = from == null ? -1 : order.indexOf(from);
        int end = order.indexOf(id);
        if (end < 0) {
            return;
        }
        if (start < 0) {
            click(id);
            return;
        }
        selected.clear();
        selected.addAll(order.subList(Math.min(start, end), Math.max(start, end) + 1));
    }

    /** Nothing selected. */
    public void clear() {
        selected.clear();
        anchor = null;
    }

    /** The selected tiles, in the order they were selected. */
    public Set<String> selected() {
        return Collections.unmodifiableSet(selected);
    }

    public int size() {
        return selected.size();
    }

    public boolean contains(String id) {
        return selected.contains(id);
    }

    /** The tile the detail pane shows: the one selected alone, else {@code null}. */
    public @Nullable String single() {
        return selected.size() == 1 ? selected.iterator().next() : null;
    }

    /** The pictures' hashes among tiles. */
    public static List<String> pictures(Collection<String> ids) {
        List<String> hashes = new ArrayList<>();
        for (String id : ids) {
            if (!id.startsWith(PIECE)) {
                hashes.add(id);
            }
        }
        return hashes;
    }

    /** The larger pictures' keys among tiles. */
    public static List<String> pieces(Collection<String> ids) {
        List<String> keys = new ArrayList<>();
        for (String id : ids) {
            if (id.startsWith(PIECE)) {
                keys.add(id.substring(PIECE.length()));
            }
        }
        return keys;
    }

    /** How many of the tiles can be added: pictures and larger pictures not sent yet. */
    public static int addable(Collection<String> ids, MapArtCache cache) {
        int count = 0;
        for (String hash : pictures(ids)) {
            Picture picture = cache.picture(hash);
            if (picture != null && picture.state() == Picture.State.NEW) {
                count++;
            }
        }
        for (String key : pieces(ids)) {
            Piece piece = cache.piece(key);
            if (piece != null && piece.canAdd()) {
                count++;
            }
        }
        return count;
    }

    /** e.g. "Add 12 to PVC Trades" */
    public static String addLabel(int addable) {
        return "Add " + addable + " to PVC Trades";
    }

    /** e.g. "Forget 12" */
    public static String forgetLabel(int selected) {
        return "Forget " + selected;
    }

    /** e.g. "Add all 40", or "Add all 40? Click again" while it asks to be sure. */
    public static String addAllLabel(int addable, boolean asking) {
        return "Add all " + addable + (asking ? "? Click again" : "");
    }
}
