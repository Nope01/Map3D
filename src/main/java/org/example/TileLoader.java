package org.example;

import org.example.database.DbAccess;
import org.example.database.Tag;
import org.example.database.Way;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Loads square map tiles around the camera on background threads.
 *
 * Worker threads query the database, triangulate each way, and merge the ways
 * into batched TileMesh chunks (CPU only). Finished chunks are queued, and the
 * render thread uploads them to the GPU, since OpenGL calls must stay on that thread.
 */
public class TileLoader {

    /** Tile edge length in world metres (Web Mercator). */
    public static final double TILE_SIZE = 1000.0;

    /** Tiles loaded in each direction from the camera's tile (3 -> 7x7 grid). */
    public static final int LOAD_RADIUS = 3;

    /** Max meshes uploaded to the GPU per frame, to avoid frame hitches. */
    private static final int MAX_UPLOADS_PER_FRAME = 8;

    /**
     * Ways per mesh chunk. A tile is sent to the render thread in chunks so
     * geometry appears while the rest of the tile is still being built,
     * while still cutting draw calls by this factor.
     */
    private static final int WAYS_PER_CHUNK = 256;

    private static final float[] DEFAULT_COLOR = {1.0f, 0.5f, 0.2f};

    private static final int WORKER_THREADS = 4;

    private static final List<String> TAG_KEYS =
            List.of("highway", "building", "amenity");

    public record TileKey(int x, int y) {
    }

    private final ExecutorService executor;

    // Tiles queued or loaded. Workers remove tiles they skip, so it is concurrent.
    private final Set<TileKey> requestedTiles = ConcurrentHashMap.newKeySet();
    // Ways crossing tile edges are returned by several tiles: only build each once.
    private final Set<String> loadedWayIds = ConcurrentHashMap.newKeySet();
    // Hand-off from worker threads to the render thread.
    private final ConcurrentLinkedQueue<TileMesh> readyMeshes = new ConcurrentLinkedQueue<>();

    // Camera tile, read by workers to skip tiles that went out of range while queued.
    // One immutable reference, so workers never see a half-updated x/y pair.
    private volatile TileKey cameraTile;

    public TileLoader() {

        AtomicInteger threadCount = new AtomicInteger();
        this.executor = Executors.newFixedThreadPool(WORKER_THREADS, runnable -> {
            Thread thread = new Thread(runnable, "tile-loader-" + threadCount.incrementAndGet());
            // Daemon threads don't keep the app alive after the window closes.
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * Queues any tiles within LOAD_RADIUS of the camera that aren't loaded yet,
     * nearest first. Call from the render thread each frame.
     */
    public void update(Vector3d cameraPosition) {
        int centreX = tileIndex(cameraPosition.x);
        int centreY = tileIndex(cameraPosition.y);

        TileKey centre = new TileKey(centreX, centreY);
        if (centre.equals(cameraTile)) {
            return;
        }
        cameraTile = centre;

        List<TileKey> missing = new ArrayList<>();
        for (int dx = -LOAD_RADIUS; dx <= LOAD_RADIUS; dx++) {
            for (int dy = -LOAD_RADIUS; dy <= LOAD_RADIUS; dy++) {
                TileKey key = new TileKey(centreX + dx, centreY + dy);
                if (!requestedTiles.contains(key)) {
                    missing.add(key);
                }
            }
        }

        missing.sort(Comparator.comparingInt(key ->
                Math.max(Math.abs(key.x() - centreX), Math.abs(key.y() - centreY))));

        for (TileKey key : missing) {
            requestedTiles.add(key);
            executor.submit(() -> loadTile(key));
        }
    }

    /**
     * Uploads finished meshes to the GPU and adds them to the scene.
     * Must be called on the render thread.
     */
    public void drainReady(List<TileMesh> meshes) {
        TileMesh mesh;
        int uploads = 0;
        while (uploads < MAX_UPLOADS_PER_FRAME && (mesh = readyMeshes.poll()) != null) {
            mesh.upload();
            meshes.add(mesh);
            uploads++;
        }
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    // ---- Worker thread ----

    private void loadTile(TileKey key) {
        // The camera moved away while this tile was queued: skip it.
        // It will be requested again if the camera comes back.
        if (!isInRange(key)) {
            requestedTiles.remove(key);
            return;
        }

        try {
            double minX = key.x() * TILE_SIZE;
            double minY = key.y() * TILE_SIZE;
            double maxX = minX + TILE_SIZE;
            double maxY = minY + TILE_SIZE;

            List<Way> ways = DbAccess.getAllWaysInBounds(
                    Projection.toLat(minY),
                    Projection.toLon(minX),
                    Projection.toLat(maxY),
                    Projection.toLon(maxX),
                    TAG_KEYS
            );

            // Vertices are stored relative to the tile's corner to keep floats small.
            Vector3d tileOrigin = new Vector3d(minX, minY, 0.0);
            TileMesh.Builder builder = new TileMesh.Builder(tileOrigin);

            for (Way way : ways) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                if (!loadedWayIds.add(way.id)) {
                    continue; // Already built by a neighbouring tile.
                }
                try {
                    OSMWayRenderer.WayGeometry geometry = buildWayGeometry(way, tileOrigin);
                    float[] color = tagColor(way);
                    builder.add(geometry.vertices, geometry.indices, color[0], color[1], color[2]);
                } catch (RuntimeException e) {
                    // Malformed way (too few nodes, etc.): skip it rather than the whole tile.
                    System.err.println("Skipping way " + way.id + ": " + e.getMessage());
                }

                // Hand off a chunk so it can be drawn while the rest of the tile builds.
                if (builder.wayCount() >= WAYS_PER_CHUNK) {
                    if (!builder.isEmpty()) {
                        readyMeshes.add(builder.build());
                    }
                    builder = new TileMesh.Builder(tileOrigin);
                }
            }

            if (!builder.isEmpty()) {
                readyMeshes.add(builder.build());
            }
        } catch (RuntimeException e) {
            System.err.println("Failed to load tile " + key + ": " + e.getMessage());
            requestedTiles.remove(key);
        }
    }

    private boolean isInRange(TileKey key) {
        TileKey centre = cameraTile;
        return Math.abs(key.x() - centre.x()) <= LOAD_RADIUS
                && Math.abs(key.y() - centre.y()) <= LOAD_RADIUS;
    }

    private static int tileIndex(double worldCoordinate) {
        return (int) Math.floor(worldCoordinate / TILE_SIZE);
    }

    /**
     * Triangulates a way with its vertices relative to the given origin.
     */
    private static OSMWayRenderer.WayGeometry buildWayGeometry(Way way, Vector3d origin) {
        List<Vector3d> worldNodes = way.wayVectors();
        List<Vector3f> nodes = new ArrayList<>(worldNodes.size());
        for (Vector3d node : worldNodes) {
            nodes.add(new Vector3f(
                    (float) (node.x - origin.x),
                    (float) (node.y - origin.y),
                    (float) (node.z - origin.z)
            ));
        }
        return OSMWayRenderer.createGeometry(nodes, isClosedWay(worldNodes));
    }

    private static boolean isClosedWay(List<Vector3d> nodes) {
        if (nodes.size() < 4) {
            return false;
        }
        Vector3d first = nodes.getFirst();
        Vector3d last = nodes.getLast();
        return first.x == last.x && first.y == last.y;
    }

    private static float[] tagColor(Way way) {
        float[] color = DEFAULT_COLOR;
        for (Tag tag : way.tags) {
            if (tag.key.equals("building")) {
                color = new float[]{0.5f, 0.0f, 0.0f};
            }
            if (tag.tag.equals("fuel")) {
                color = new float[]{0.0f, 0.4f, 0.2f};
            }
            if (tag.key.equals("highway")) {
                color = new float[]{0.3f, 0.3f, 0.3f};
            }
            if (tag.key.equals("waterway")) {
                color = new float[]{0.0f, 0.0f, 0.6f};
            }
        }
        return color;
    }
}
