package org.example.tiles;

import org.example.geometry.Projection;
import org.example.geometry.WayGeometryBuilder;
import org.example.render.TileMesh;
import org.example.selection.WayInfo;

import org.example.database.DbAccess;
import org.example.database.Tag;
import org.example.database.Way;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    /** Tiles loaded in each direction from the camera's tile (5 -> 11x11 grid). */
    public static final int LOAD_RADIUS = 5;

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
            List.of("highway", "building");

    /**
     * Render layers, drawn at increasing heights so overlapping ways never
     * share a depth (no z-fighting) and the way you see on top is the one picked.
     */
    public static final int LAYER_AREA = 0;
    public static final int LAYER_ROAD = 1;
    public static final int LAYER_BUILDING = 2;
    /** Height in metres between layers: invisible from above, but enough for the depth buffer. */
    private static final float LAYER_HEIGHT = 1.0f;

    public record TileKey(int x, int y) {
    }

    /** The ways owned by a loaded tile. */
    public record LoadedTile(TileKey key, List<WayInfo> ways) {
    }

    private final ExecutorService executor;

    // Tiles queued or loaded. Workers remove tiles they skip, so it is concurrent.
    private final Set<TileKey> requestedTiles = ConcurrentHashMap.newKeySet();
    // Ways owned by each loaded tile (a way belongs to the tile holding its first node).
    private final Map<TileKey, LoadedTile> loadedTiles = new ConcurrentHashMap<>();
    // Lookup from GPU pick ID to way. Pick ID 0 is reserved for "nothing".
    private final Map<Integer, WayInfo> waysByPickId = new ConcurrentHashMap<>();
    private final AtomicInteger nextPickId = new AtomicInteger(1);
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

    /** The way with this pick ID, or null if none (0 = empty pixel). */
    public WayInfo getWayByPickId(int pickId) {
        return pickId == 0 ? null : waysByPickId.get(pickId);
    }

    /** The ways owned by a tile, or null if it isn't loaded. */
    public LoadedTile getLoadedTile(TileKey key) {
        return loadedTiles.get(key);
    }

    public static TileKey tileAt(double worldX, double worldY) {
        return new TileKey(tileIndex(worldX), tileIndex(worldY));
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
            List<WayInfo> ownedWays = new ArrayList<>();

            for (Way way : ways) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                // A way crossing tile edges is returned by every tile it touches.
                // Only the tile holding its first node builds it, so ownership is
                // fixed rather than depending on which worker gets there first.
                if (way.nodes.isEmpty() || !key.equals(tileAt(way.nodes.getFirst().coords.x,
                        way.nodes.getFirst().coords.y))) {
                    continue;
                }
                try {
                    int layer = layerOf(way);
                    WayGeometryBuilder.WayGeometry geometry =
                            buildWayGeometry(way, tileOrigin, layer * LAYER_HEIGHT);
                    float[] color = tagColor(way);

                    WayInfo info = createWayInfo(way, key, layer);
                    builder.add(geometry.vertices(), geometry.indices(),
                            color[0], color[1], color[2], info.pickId());
                    ownedWays.add(info);
                    waysByPickId.put(info.pickId(), info);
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

            loadedTiles.put(key, new LoadedTile(key, List.copyOf(ownedWays)));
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

    private WayInfo createWayInfo(Way way, TileKey key, int layer) {
        Map<String, String> tags = new LinkedHashMap<>();
        for (Tag tag : way.tags) {
            tags.put(tag.key, tag.tag);
        }
        return new WayInfo(
                nextPickId.getAndIncrement(),
                way.id,
                key,
                Collections.unmodifiableMap(tags),
                way.nodes.size(),
                isClosedWay(way.wayVectors()),
                layer
        );
    }

    private static int layerOf(Way way) {
        int layer = LAYER_AREA;
        for (Tag tag : way.tags) {
            if (tag.key.equals("building")) {
                return LAYER_BUILDING;
            }
            if (tag.key.equals("highway")) {
                layer = LAYER_ROAD;
            }
        }
        return layer;
    }

    /**
     * Triangulates a way with its vertices relative to the given origin, at height z.
     */
    private static WayGeometryBuilder.WayGeometry buildWayGeometry(Way way, Vector3d origin, float z) {
        List<Vector3d> worldNodes = way.wayVectors();
        List<Vector3f> nodes = new ArrayList<>(worldNodes.size());
        for (Vector3d node : worldNodes) {
            nodes.add(new Vector3f(
                    (float) (node.x - origin.x),
                    (float) (node.y - origin.y),
                    z
            ));
        }
        return WayGeometryBuilder.createGeometry(nodes, isClosedWay(worldNodes));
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
