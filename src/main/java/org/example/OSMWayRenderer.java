
package org.example;

import org.joml.Vector3f;
import org.example.Polygon;

import java.util.ArrayList;
import java.util.List;
import org.example.PolygonTriangulator.*;

import static org.lwjgl.opengl.GL11.*;

public class OSMWayRenderer {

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

    /**
     * Creates geometry from an OSM way.
     *
     * @param nodes  Ordered way nodes.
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

        if (closed) {
            return createPolygon(nodes);
        }

        return createLine(nodes, 5.0f);
    }

    private static WayGeometry createPolygon(
            List<Vector3f> nodes
    ) {

        List<Vector3f> ring = new ArrayList<>(nodes);

        // Remove duplicate closing vertex.
        if (ring.size() > 1) {
            Vector3f first = ring.get(0);
            Vector3f last = ring.get(ring.size() - 1);

            if (first.x == last.x && first.y == last.y) {
                ring.remove(ring.size() - 1);
            }
        }

        if (ring.size() < 3) {
            throw new IllegalArgumentException(
                    "Closed way requires at least 3 unique nodes"
            );
        }

        List<List<Vector3f>> rings = List.of(ring);

        PolygonTriangulator.Result result =
                PolygonTriangulator.triangulate(rings);

        return new WayGeometry(
                result.getVerticesFloat(),
                result.indices,
                WayType.POLYGON
        );
    }





    private static WayGeometry createLine(List<Vector3f> nodes, float width) {

        if (nodes == null || nodes.size() < 2) {
            throw new IllegalArgumentException(
                    "At least two points are required"
            );
        }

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

            Vector3f previous = points.get(points.size() - 1);

            double dx = point.x - previous.x;
            double dy = point.y - previous.y;

            // Ignore points less than 1 mm apart.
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

        // Calculate segment directions and normals.
        double[] directionX = new double[pointCount - 1];
        double[] directionY = new double[pointCount - 1];

        double[] normalX = new double[pointCount - 1];
        double[] normalY = new double[pointCount - 1];

        for (int i = 0; i < pointCount - 1; i++) {

            Vector3f a = points.get(i);
            Vector3f b = points.get(i + 1);

            double dx = b.x - a.x;
            double dy = b.y - a.y;

            double length = Math.hypot(dx, dy);

            directionX[i] = dx / length;
            directionY[i] = dy / length;

            // Left-facing normal.
            normalX[i] = -directionY[i];
            normalY[i] = directionX[i];
        }

        // Two vertices per centreline point.
        float[] vertices = new float[pointCount * 6];

        final double MITER_LIMIT = 4.0;

        for (int i = 0; i < pointCount; i++) {

            double offsetX;
            double offsetY;

            if (i == 0) {

                offsetX = normalX[0] * width * 0.5;
                offsetY = normalY[0] * width * 0.5;

            } else if (i == pointCount - 1) {

                int last = pointCount - 2;

                offsetX = normalX[last] * width * 0.5;
                offsetY = normalY[last] * width * 0.5;

            } else {

                // Calculate the miter direction.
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

        // Generate clockwise triangles.
        int[] indices = new int[(pointCount - 1) * 6];

        int index = 0;

        for (int i = 0; i < pointCount - 1; i++) {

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

