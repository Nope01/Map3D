package org.example.tiles;

import org.example.geometry.Projection;
import org.example.geometry.WayGeometryBuilder;
import org.example.render.TileMesh;
import org.example.selection.WayInfo;
import org.example.style.WayStyle;
import org.example.style.WayStyles;

import org.example.database.DbAccess;
import org.example.database.Tag;
import org.example.database.Way;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Loads square map tiles around the camera on background threads.
 *
 * Worker threads query the database, triangulate each way, and merge the ways
 * into batched TileMesh chunks (CPU only). Finished chunks are queued, and the
 * render thread uploads them to the GPU, since OpenGL calls must stay on that thread.
 *
 * Which ways are loaded is set by tag filters (e.g. highway=*, amenity=fuel), which
 * can change at runtime:
 *  - adding a filter queues a job per tile that loads only the ways the new filter
 *    matches and the existing filters don't, and appends them to the tile;
 *  - removing a filter rebuilds each tile with the remaining filters, keeping the
 *    old meshes on screen until the new ones are ready.
 *
 * Every job carries its tile's generation. A rebuild gives the tile a new
 * generation, so results from jobs started before it are thrown away.
 *
 * Tile state, filters and meshes belong to the render thread; workers only read
 * the immutable Job they were given.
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


    private static final int WORKER_THREADS = 4;

    /**
     * Each style layer (WayStyles.LAYER_*) is drawn this many metres above the one
     * below, so overlapping ways never z-fight and the way seen on top is the one picked.
     * Invisible from above, but enough for the depth buffer.
     */
    private static final float LAYER_HEIGHT = 1.0f;

    public record TileKey(int x, int y) {
    }

    /**
     * Work for one tile.
     *
     * @param include    Load ways matching any of these filters...
     * @param exclude    ...except ways matching any of these (already loaded by earlier jobs).
     * @param replace    True for a rebuild: its meshes replace the tile's when it finishes.
     * @param skippable  True for a first load, which is dropped if the camera moves away first.
     */
    private record Job(long id, TileKey key, long generation, List<TagFilter> include,
                       List<TagFilter> exclude, boolean replace, boolean skippable) {
    }

    /** Messages from workers to the render thread. */
    private sealed interface JobResult permits Chunk, Finished {
        Job job();
    }

    /** Part of a tile, ready to upload. */
    private record Chunk(Job job, TileMesh mesh) implements JobResult {
    }

    /** A job is done. skipped = it never ran because the tile went out of range. */
    private record Finished(Job job, List<WayInfo> ways, boolean skipped) implements JobResult {
    }

    /** Render-thread state for a tile that is loading or loaded. */
    private static final class TileState {
        long generation;
        boolean loaded;
        final List<TileMesh> meshes = new ArrayList<>();
        final List<WayInfo> ways = new ArrayList<>();
        // Meshes from unfinished rebuild jobs, shown when the job finishes.
        final Map<Long, List<TileMesh>> staged = new HashMap<>();
    }

    private final ExecutorService executor;

    // Tiles loading or loaded (render thread only).
    private final Map<TileKey, TileState> tiles = new HashMap<>();
    // Every mesh on screen, flattened for the scene (render thread only).
    private final List<TileMesh> meshes = new ArrayList<>();
    // Active filters (render thread only).
    private final List<TagFilter> filters = new ArrayList<>();

    // Lookup from GPU pick ID to way. Pick ID 0 is reserved for "nothing".
    private final Map<Integer, WayInfo> waysByPickId = new ConcurrentHashMap<>();
    private final AtomicInteger nextPickId = new AtomicInteger(1);
    // Hand-off from worker threads to the render thread.
    private final ConcurrentLinkedQueue<JobResult> results = new ConcurrentLinkedQueue<>();

    private final AtomicLong nextJobId = new AtomicLong(1);
    // Generations come from one counter, so a re-requested tile never reuses an old one.
    private long nextGeneration = 1;

    // Camera tile, read by workers to skip tiles that went out of range while queued.
    // One immutable reference, so workers never see a half-updated x/y pair.
    private volatile TileKey cameraTile;

    /** @param initialFilters The filters active at startup (e.g. from MAP_DEFAULT_TAGS). */
    public TileLoader(List<TagFilter> initialFilters) {
        for (TagFilter filter : initialFilters) {
            if (canAdd(filter) == null) {
                filters.add(filter);
            }
        }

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
                if (!tiles.containsKey(key)) {
                    missing.add(key);
                }
            }
        }

        missing.sort(Comparator.comparingInt(key -> distanceFromCamera(key, centre)));

        for (TileKey key : missing) {
            TileState state = new TileState();
            state.generation = nextGeneration++;
            tiles.put(key, state);
            submit(key, state.generation, List.copyOf(filters), List.of(), false, true);
        }
    }

    /**
     * Applies finished work from the workers: uploads meshes to the GPU, swaps in
     * rebuilt tiles and discards stale results. Must be called on the render thread.
     */
    public void processResults() {
        int uploads = 0;
        JobResult result;
        while (uploads < MAX_UPLOADS_PER_FRAME && (result = results.poll()) != null) {
            TileState state = tiles.get(result.job().key());
            boolean current = state != null && state.generation == result.job().generation();

            if (result instanceof Chunk chunk) {
                if (!current) {
                    // Never uploaded, so there is nothing on the GPU to free.
                    continue;
                }
                chunk.mesh().upload();
                uploads++;
                if (chunk.job().replace()) {
                    state.staged.computeIfAbsent(chunk.job().id(), id -> new ArrayList<>()).add(chunk.mesh());
                } else {
                    state.meshes.add(chunk.mesh());
                    meshes.add(chunk.mesh());
                }
            } else if (result instanceof Finished finished) {
                applyFinished(finished, state, current);
            }
        }
    }

    private void applyFinished(Finished finished, TileState state, boolean current) {
        Job job = finished.job();
        if (!current) {
            forgetWays(finished.ways());
            if (state != null) {
                deleteAll(state.staged.remove(job.id()));
            }
            return;
        }

        if (finished.skipped()) {
            // A first load dropped because the camera moved away: forget the tile
            // so it is requested again when it comes back into range.
            tiles.remove(job.key());
            removeMeshes(state.meshes);
            forgetWays(state.ways);
            state.staged.values().forEach(TileLoader::deleteAll);
            return;
        }

        if (job.replace()) {
            removeMeshes(state.meshes);
            forgetWays(state.ways);
            state.meshes.clear();
            state.ways.clear();
            List<TileMesh> staged = state.staged.remove(job.id());
            if (staged != null) {
                state.meshes.addAll(staged);
                meshes.addAll(staged);
            }
        }
        state.ways.addAll(finished.ways());
        state.loaded = true;
    }

    /** Every mesh currently on screen. Render thread only; don't modify. */
    public List<TileMesh> getMeshes() {
        return meshes;
    }

    // ---- Filters (render thread, e.g. from the GUI) ----

    /** The active filters, in the order they were added. */
    public List<TagFilter> getFilters() {
        return Collections.unmodifiableList(filters);
    }

    /** Why the filter can't be added, or null if it can. */
    public String canAdd(TagFilter filter) {
        for (TagFilter existing : filters) {
            if (filter.isCoveredBy(existing)) {
                return existing.equals(filter)
                        ? filter + " is already shown"
                        : filter + " is already shown by " + existing;
            }
        }
        return null;
    }

    /**
     * Shows ways matching the filter, in loaded tiles and all tiles loaded later.
     * Loaded tiles only fetch the ways that weren't already loaded.
     *
     * @return false if the filter is already covered by an active one.
     */
    public boolean addFilter(TagFilter filter) {
        if (canAdd(filter) != null) {
            return false;
        }
        List<TagFilter> previous = List.copyOf(filters);
        filters.add(filter);

        // Jobs already queued at this generation cover the previous filters,
        // so each tile only needs the new filter's extra ways.
        for (TileKey key : tilesNearestFirst()) {
            submit(key, tiles.get(key).generation, List.of(filter), previous, false, false);
        }
        return true;
    }

    /** Stops showing ways matched by the filter, rebuilding every tile without it. */
    public boolean removeFilter(TagFilter filter) {
        if (!filters.remove(filter)) {
            return false;
        }
        List<TagFilter> remaining = List.copyOf(filters);
        for (TileKey key : tilesNearestFirst()) {
            TileState state = tiles.get(key);
            state.generation = nextGeneration++;
            submit(key, state.generation, remaining, List.of(), true, false);
        }
        return true;
    }

    /** The way with this pick ID, or null if none (0 = empty pixel). */
    public WayInfo getWayByPickId(int pickId) {
        return pickId == 0 ? null : waysByPickId.get(pickId);
    }

    public int getLoadedTileCount() {
        int count = 0;
        for (TileState state : tiles.values()) {
            if (state.loaded) {
                count++;
            }
        }
        return count;
    }

    /** The ways owned by a tile, or an empty list if it isn't loaded. Render thread only. */
    public List<WayInfo> getTileWays(TileKey key) {
        TileState state = tiles.get(key);
        return state == null ? List.of() : Collections.unmodifiableList(state.ways);
    }

    public static TileKey tileAt(double worldX, double worldY) {
        return new TileKey(tileIndex(worldX), tileIndex(worldY));
    }

    /** Stops the workers and frees every mesh. Render thread only. */
    public void shutdown() {
        executor.shutdownNow();
        for (TileState state : tiles.values()) {
            state.staged.values().forEach(TileLoader::deleteAll);
        }
        deleteAll(meshes);
        meshes.clear();
        tiles.clear();
    }

    // ---- Render-thread helpers ----

    private void submit(TileKey key, long generation, List<TagFilter> include, List<TagFilter> exclude,
                        boolean replace, boolean skippable) {
        Job job = new Job(nextJobId.getAndIncrement(), key, generation, include, exclude, replace, skippable);
        executor.submit(() -> runJob(job));
    }

    private List<TileKey> tilesNearestFirst() {
        TileKey centre = cameraTile;
        List<TileKey> keys = new ArrayList<>(tiles.keySet());
        if (centre != null) {
            keys.sort(Comparator.comparingInt(key -> distanceFromCamera(key, centre)));
        }
        return keys;
    }

    private static int distanceFromCamera(TileKey key, TileKey centre) {
        return Math.max(Math.abs(key.x() - centre.x()), Math.abs(key.y() - centre.y()));
    }

    /** Takes meshes off screen and frees them. */
    private void removeMeshes(List<TileMesh> tileMeshes) {
        if (tileMeshes.isEmpty()) {
            return;
        }
        Set<TileMesh> toRemove = Collections.newSetFromMap(new IdentityHashMap<>());
        toRemove.addAll(tileMeshes);
        meshes.removeIf(toRemove::contains);
        deleteAll(tileMeshes);
    }

    private static void deleteAll(List<TileMesh> list) {
        if (list != null) {
            list.forEach(TileMesh::delete);
        }
    }

    private void forgetWays(List<WayInfo> ways) {
        for (WayInfo way : ways) {
            waysByPickId.remove(way.pickId());
        }
    }

    // ---- Worker thread ----

    private void runJob(Job job) {
        TileKey key = job.key();
        // The camera moved away while this tile was queued: skip it.
        // It will be requested again if the camera comes back.
        if (job.skippable() && !isInRange(key)) {
            results.add(new Finished(job, List.of(), true));
            return;
        }

        List<WayInfo> ownedWays = new ArrayList<>();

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
                    job.include(),
                    job.exclude()
            );

            // Vertices are stored relative to the tile's corner to keep floats small.
            Vector3d tileOrigin = new Vector3d(minX, minY, 0.0);
            TileMesh.Builder builder = new TileMesh.Builder(tileOrigin);

            for (Way way : ways) {
                if (Thread.currentThread().isInterrupted()) {
                    forgetWays(ownedWays);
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
                    Map<String, String> tags = tagMap(way);
                    WayStyle style = WayStyles.forTags(tags);
                    WayGeometryBuilder.WayGeometry geometry = buildWayGeometry(
                            way, tileOrigin, style.layer() * LAYER_HEIGHT, style.lineWidth());

                    WayInfo info = createWayInfo(way, key, style.layer(), tags);
                    builder.add(geometry.vertices(), geometry.indices(),
                            style.r(), style.g(), style.b(), info.pickId());
                    ownedWays.add(info);
                    waysByPickId.put(info.pickId(), info);
                } catch (RuntimeException e) {
                    // Malformed way (too few nodes, etc.): skip it rather than the whole tile.
                    System.err.println("Skipping way " + way.id + ": " + e.getMessage());
                }

                // Hand off a chunk so it can be drawn while the rest of the tile builds.
                if (builder.wayCount() >= WAYS_PER_CHUNK) {
                    if (!builder.isEmpty()) {
                        results.add(new Chunk(job, builder.build()));
                    }
                    builder = new TileMesh.Builder(tileOrigin);
                }
            }

            if (!builder.isEmpty()) {
                results.add(new Chunk(job, builder.build()));
            }

            results.add(new Finished(job, List.copyOf(ownedWays), false));
        } catch (RuntimeException e) {
            System.err.println("Failed to load tile " + key + ": " + e.getMessage());
            // Treated like a skip for first loads, so the tile is requested again later.
            results.add(new Finished(job, List.copyOf(ownedWays), job.skippable()));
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

    private WayInfo createWayInfo(Way way, TileKey key, int layer, Map<String, String> tags) {
        return new WayInfo(
                nextPickId.getAndIncrement(),
                way.id,
                key,
                tags,
                way.nodes.size(),
                isClosedWay(way.wayVectors()),
                layer
        );
    }

    private static Map<String, String> tagMap(Way way) {
        Map<String, String> tags = new LinkedHashMap<>();
        for (Tag tag : way.tags) {
            tags.put(tag.key, tag.tag);
        }
        return Collections.unmodifiableMap(tags);
    }

    /**
     * Triangulates a way with its vertices relative to the given origin, at height z.
     */
    private static WayGeometryBuilder.WayGeometry buildWayGeometry(
            Way way, Vector3d origin, float z, float lineWidth) {
        List<Vector3d> worldNodes = way.wayVectors();
        List<Vector3f> nodes = new ArrayList<>(worldNodes.size());
        for (Vector3d node : worldNodes) {
            nodes.add(new Vector3f(
                    (float) (node.x - origin.x),
                    (float) (node.y - origin.y),
                    z
            ));
        }
        return WayGeometryBuilder.createGeometry(nodes, isClosedWay(worldNodes), lineWidth);
    }

    private static boolean isClosedWay(List<Vector3d> nodes) {
        if (nodes.size() < 4) {
            return false;
        }
        Vector3d first = nodes.getFirst();
        Vector3d last = nodes.getLast();
        return first.x == last.x && first.y == last.y;
    }
}
