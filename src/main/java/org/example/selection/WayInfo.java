package org.example.selection;

import org.example.tiles.TileLoader;

import java.util.Map;

/**
 * Lightweight record of a way that is currently loaded and rendered.
 * Kept for every loaded way so it can be looked up instantly when picked.
 *
 * @param pickId    Small integer written to the GPU pick buffer (never 0).
 * @param wayId     OSM way ID.
 * @param tile      The tile that owns this way.
 * @param tags      OSM tags (unmodifiable).
 * @param nodeCount Number of nodes in the way.
 * @param closed    True if rendered as a filled polygon, false if as a line.
 * @param layer     Render layer (higher draws on top).
 */
public record WayInfo(
        int pickId,
        String wayId,
        TileLoader.TileKey tile,
        Map<String, String> tags,
        int nodeCount,
        boolean closed,
        int layer
) {

    @Override
    public String toString() {
        return "Way " + wayId
                + " (" + (closed ? "polygon" : "line") + ", " + nodeCount + " nodes, tile "
                + tile.x() + "," + tile.y() + ")"
                + " tags=" + tags;
    }
}
