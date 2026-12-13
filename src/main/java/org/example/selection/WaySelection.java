package org.example.selection;

import org.example.database.DbAccess;
import org.example.database.Node;
import org.example.database.Way;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The currently hovered and selected ways. This is the state a GUI should read.
 *
 * hovered and selected are set on the render thread from the pick buffer, so they
 * always refer to a way that is loaded and visible. selectedDetails (the full way,
 * with nodes) is fetched from the database by way ID on a background thread; looking
 * it up by ID means it is always the exact way that was clicked.
 *
 * All fields are volatile so other threads (e.g. a GUI) can read them safely.
 */
public class WaySelection {

    private volatile WayInfo hovered;
    private volatile WayInfo selected;
    private volatile Way selectedDetails;

    private final ExecutorService detailLoader = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "way-details");
        thread.setDaemon(true);
        return thread;
    });

    /** The way under the cursor, or null. */
    public WayInfo getHovered() {
        return hovered;
    }

    /** The selected way, or null. Available immediately after the click. */
    public WayInfo getSelected() {
        return selected;
    }

    /** Full details (nodes with lat/lon) of the selected way, or null while loading. */
    public Way getSelectedDetails() {
        return selectedDetails;
    }

    public int getHoveredPickId() {
        WayInfo way = hovered;
        return way == null ? 0 : way.pickId();
    }

    public int getSelectedPickId() {
        WayInfo way = selected;
        return way == null ? 0 : way.pickId();
    }

    public void setHovered(WayInfo way) {
        hovered = way;
    }

    /** Selects a way, or clears the selection when given null. */
    public void select(WayInfo way) {
        if (way == selected) {
            return;
        }
        selected = way;
        selectedDetails = null;

        if (way == null) {
            System.out.println("Selection cleared");
            return;
        }

        System.out.println("Selected " + way);
        detailLoader.submit(() -> loadDetails(way));
    }

    public void shutdown() {
        detailLoader.shutdownNow();
    }

    private void loadDetails(WayInfo way) {
        Way details = DbAccess.getWayById(way.wayId());

        // Ignore the result if another way was selected while this one loaded.
        if (selected != way) {
            return;
        }
        selectedDetails = details;

        if (details == null || details.nodes.isEmpty()) {
            System.out.println("  Could not load details for way " + way.wayId());
            return;
        }
        Node first = details.nodes.getFirst();
        Node last = details.nodes.getLast();
        System.out.println("  Details loaded: " + details.nodes.size() + " nodes, first "
                + first.lat + ", " + first.lon + "  last " + last.lat + ", " + last.lon);
    }
}
