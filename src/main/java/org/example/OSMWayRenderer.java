
package org.example;

import org.joml.Vector3f;
import org.maplibre.earcut4j.Earcut;

import java.util.ArrayList;
import java.util.List;

public class OSMWayRenderer {

    private static final double EARTH_RADIUS = 6378137.0;
    private static final float EPSILON = 0.0000001f;
    private static final double MITER_LIMIT = 4.0;

    public enum WayType {
        POLYGON,
        LINE
    }

    public static class WayGeometry {
        public final float[] vertices;
        public final int[] indices;
        public final WayType type;

        public WayGeometry(
                float[] vertices,
                int[] indices,
                WayType type
        ) {
            this.vertices = vertices;
            this.indices = indices;
            this.type = type;
        }
    }

    private OSMWayRenderer() {
    }

    /**
     * Creates geometry from an OSM way.
     *
     * @param nodes Ordered way nodes.
     * @param closed Whether the original OSM way is closed.
     */
    public static WayGeometry createGeometry(
            List<Vector3f> nodes,
            boolean closed
    ) {
        if (nodes == null || nodes.size() < 2) {
            throw new IllegalArgumentException(
                    "Way requires at least 2 nodes"
            );
        }

        return closed
                ? createPolygon(List.of(nodes))
                : createLine(nodes, 5.0f);
    }

    /**
     * Creates geometry from polygon rings.
     *
     * rings[0] = outer ring
     * rings[1..n] = inner rings (holes).
     */
    public static WayGeometry createPolygon(
            List<List<Vector3f>> rings
    ) {
        if (rings == null || rings.isEmpty()) {
            throw new IllegalArgumentException(
                    "Polygon requires an outer ring"
            );
        }

        List<Vector3f> vertices = new ArrayList<>();
        List<Integer> holeIndices = new ArrayList<>();

        // Clean outer ring.
        List<Vector3f> outer = cleanRing(rings.get(0));

        if (outer.size() < 3) {
            throw new IllegalArgumentException(
                    "Outer ring requires at least 3 vertices"
            );
        }

        // Establish local projection origin.
        double originLon = outer.stream()
                .mapToDouble(v -> v.x)
                .average()
                .orElseThrow();

        double originLat = outer.stream()
                .mapToDouble(v -> v.y)
                .average()
                .orElseThrow();

        double originLonRad = Math.toRadians(originLon);
        double originLatRad = Math.toRadians(originLat);

        double cosLatitude = Math.cos(originLatRad);

        // Clean and flatten all rings.
        for (int ringIndex = 0;
             ringIndex < rings.size();
             ringIndex++) {

            List<Vector3f> ring = ringIndex == 0
                    ? outer
                    : cleanRing(rings.get(ringIndex));

            if (ringIndex > 0 && ring.size() < 3) {
                continue;
            }

            if (ringIndex > 0) {
                holeIndices.add(vertices.size());
            }

            vertices.addAll(ring);
        }

        // Project longitude and latitude into local metres.
        double[] coordinates = new double[vertices.size() * 2];
        float[] vertexArray = new float[vertices.size() * 3];

        for (int i = 0; i < vertices.size(); i++) {

            Vector3f vertex = vertices.get(i);

            double lon = Math.toRadians(vertex.x);
            double lat = Math.toRadians(vertex.y);

            coordinates[i * 2] =
                    EARTH_RADIUS *
                            (lon - originLonRad) *
                            cosLatitude;

            coordinates[i * 2 + 1] =
                    EARTH_RADIUS *
                            (lat - originLatRad);

            vertexArray[i * 3] = vertex.x;
            vertexArray[i * 3 + 1] = vertex.y;
            vertexArray[i * 3 + 2] = vertex.z;
        }

        int[] holes = holeIndices.stream()
                .mapToInt(Integer::intValue)
                .toArray();

        // Earcut triangulation.
        int[] indices = Earcut.earcut(
                        coordinates,
                        holes.length == 0 ? null : holes,
                        2
                ).stream()
                .mapToInt(Integer::intValue)
                .toArray();

        ensureCounterClockwise(coordinates, indices);

        return new WayGeometry(
                vertexArray,
                indices,
                WayType.POLYGON
        );
    }

    /**
     * Removes consecutive duplicates and repeated closing vertices.
     */
    private static List<Vector3f> cleanRing(
            List<Vector3f> ring
    ) {
        List<Vector3f> result = new ArrayList<>();

        if (ring == null) {
            return result;
        }

        for (Vector3f vertex : ring) {

            if (vertex == null ||
                    !Float.isFinite(vertex.x) ||
                    !Float.isFinite(vertex.y) ||
                    !Float.isFinite(vertex.z)) {

                throw new IllegalArgumentException(
                        "Polygon vertices must have finite coordinates"
                );
            }

            if (result.isEmpty() ||
                    !samePosition(
                            result.get(result.size() - 1),
                            vertex
                    )) {

                result.add(new Vector3f(vertex));
            }
        }

        if (result.size() > 1 &&
                samePosition(
                        result.getFirst(),
                        result.getLast()
                )) {

            result.removeLast();
        }

        return result;
    }

    private static boolean samePosition(
            Vector3f a,
            Vector3f b
    ) {
        return Math.abs(a.x - b.x) < EPSILON &&
                Math.abs(a.y - b.y) < EPSILON;
    }

    /**
     * Ensures all triangles have counter-clockwise winding.
     */
    private static void ensureCounterClockwise(
            double[] coordinates,
            int[] indices
    ) {
        for (int i = 0; i + 2 < indices.length; i += 3) {

            int a = indices[i];
            int b = indices[i + 1];
            int c = indices[i + 2];

            double ax = coordinates[a * 2];
            double ay = coordinates[a * 2 + 1];

            double bx = coordinates[b * 2];
            double by = coordinates[b * 2 + 1];

            double cx = coordinates[c * 2];
            double cy = coordinates[c * 2 + 1];

            double cross =
                    (bx - ax) * (cy - ay) -
                            (by - ay) * (cx - ax);

            if (cross < 0) {
                indices[i + 1] = c;
                indices[i + 2] = b;
            }
        }
    }

    /**
     * Converts an open OSM way into solid strip geometry.
     *
     * Two vertices are generated per centreline point.
     */
    private static WayGeometry createLine(
            List<Vector3f> nodes,
            float width
    ) {
        if (!Float.isFinite(width) || width <= 0.0f) {
            throw new IllegalArgumentException(
                    "Width must be finite and positive"
            );
        }

        // Remove consecutive duplicate points.
        List<Vector3f> points = new ArrayList<>();

        for (Vector3f point : nodes) {

            if (point == null ||
                    !Float.isFinite(point.x) ||
                    !Float.isFinite(point.y) ||
                    !Float.isFinite(point.z)) {

                throw new IllegalArgumentException(
                        "Points must have finite coordinates"
                );
            }

            if (points.isEmpty()) {
                points.add(new Vector3f(point));
                continue;
            }

            Vector3f previous = points.getLast();

            double dx = point.x - previous.x;
            double dy = point.y - previous.y;

            if (Math.hypot(dx, dy) > 0.001) {
                points.add(new Vector3f(point));
            }
        }

        if (points.size() < 2) {
            throw new IllegalArgumentException(
                    "At least two distinct points are required"
            );
        }

        int pointCount = points.size();
        int segmentCount = pointCount - 1;

        double[] normalX = new double[segmentCount];
        double[] normalY = new double[segmentCount];

        // Calculate segment normals.
        for (int i = 0; i < segmentCount; i++) {

            Vector3f a = points.get(i);
            Vector3f b = points.get(i + 1);

            double dx = b.x - a.x;
            double dy = b.y - a.y;

            double length = Math.hypot(dx, dy);

            normalX[i] = -dy / length;
            normalY[i] = dx / length;
        }

        float[] vertices = new float[pointCount * 6];

        // Generate left and right edges.
        for (int i = 0; i < pointCount; i++) {

            double offsetX;
            double offsetY;

            if (i == 0 || i == pointCount - 1) {

                int segment = i == 0 ? 0 : segmentCount - 1;

                offsetX = normalX[segment] * width * 0.5;
                offsetY = normalY[segment] * width * 0.5;

            } else {

                double miterX = normalX[i - 1] + normalX[i];
                double miterY = normalY[i - 1] + normalY[i];

                double miterLength = Math.hypot(miterX, miterY);

                if (miterLength < 1.0e-8) {

                    offsetX = normalX[i] * width * 0.5;
                    offsetY = normalY[i] * width * 0.5;

                } else {

                    miterX /= miterLength;
                    miterY /= miterLength;

                    double denominator =
                            miterX * normalX[i] +
                                    miterY * normalY[i];

                    double length = Math.abs(denominator) < 1.0e-6
                            ? width * 0.5
                            : (width * 0.5) / denominator;

                    double maxLength = width * 0.5 * MITER_LIMIT;

                    length = Math.max(
                            -maxLength,
                            Math.min(maxLength, length)
                    );

                    offsetX = miterX * length;
                    offsetY = miterY * length;
                }
            }

            Vector3f point = points.get(i);

            int vertex = i * 6;

            // Left edge.
            vertices[vertex] = (float) (point.x + offsetX);
            vertices[vertex + 1] = (float) (point.y + offsetY);
            vertices[vertex + 2] = point.z;

            // Right edge.
            vertices[vertex + 3] = (float) (point.x - offsetX);
            vertices[vertex + 4] = (float) (point.y - offsetY);
            vertices[vertex + 5] = point.z;
        }

        // Generate triangle indices.
        int[] indices = new int[segmentCount * 6];

        int index = 0;

        for (int i = 0; i < segmentCount; i++) {

            int leftA = i * 2;
            int rightA = leftA + 1;

            int leftB = (i + 1) * 2;
            int rightB = leftB + 1;

            indices[index++] = leftA;
            indices[index++] = leftB;
            indices[index++] = rightA;

            indices[index++] = rightA;
            indices[index++] = leftB;
            indices[index++] = rightB;
        }

        return new WayGeometry(
                vertices,
                indices,
                WayType.POLYGON
        );
    }
}
