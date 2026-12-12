package org.example;

import org.joml.FrustumIntersection;
import org.joml.Vector3d;
import org.lwjgl.BufferUtils;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;

/**
 * Many ways merged into a single vertex/index buffer, drawn with one draw call.
 *
 * Vertices are interleaved as x, y, z, r, g, b. Positions are relative to
 * worldOrigin (a tile corner) so they stay small enough for float precision.
 * Built on a worker thread; upload(), draw() and delete() must run on the render thread.
 */
public class TileMesh {

    private static final int FLOATS_PER_VERTEX = 6;
    private static final int STRIDE_BYTES = FLOATS_PER_VERTEX * Float.BYTES;

    private final Vector3d worldOrigin;
    private final int indexCount;

    // Axis-aligned bounding box, relative to worldOrigin. Used for frustum culling.
    private final float minX, minY, minZ, maxX, maxY, maxZ;

    // CPU copies, released after upload.
    private float[] vertices;
    private int[] indices;

    private int vaoId, vboId, eboId;
    private boolean uploaded;

    private TileMesh(Vector3d worldOrigin, float[] vertices, int[] indices, float[] bounds) {
        this.worldOrigin = new Vector3d(worldOrigin);
        this.vertices = vertices;
        this.indices = indices;
        this.indexCount = indices.length;
        this.minX = bounds[0];
        this.minY = bounds[1];
        this.minZ = bounds[2];
        this.maxX = bounds[3];
        this.maxY = bounds[4];
        this.maxZ = bounds[5];
    }

    public void upload() {
        if (uploaded) {
            return;
        }

        vaoId = glGenVertexArrays();
        glBindVertexArray(vaoId);

        FloatBuffer vertexBuffer = BufferUtils.createFloatBuffer(vertices.length);
        vertexBuffer.put(vertices).flip();
        vboId = glGenBuffers();
        glBindBuffer(GL_ARRAY_BUFFER, vboId);
        glBufferData(GL_ARRAY_BUFFER, vertexBuffer, GL_STATIC_DRAW);

        // Attribute 0: position, attribute 1: colour.
        glVertexAttribPointer(0, 3, GL_FLOAT, false, STRIDE_BYTES, 0);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(1, 3, GL_FLOAT, false, STRIDE_BYTES, 3L * Float.BYTES);
        glEnableVertexAttribArray(1);

        IntBuffer indexBuffer = BufferUtils.createIntBuffer(indices.length);
        indexBuffer.put(indices).flip();
        eboId = glGenBuffers();
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, eboId);
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, indexBuffer, GL_STATIC_DRAW);

        glBindVertexArray(0);

        // The GPU has its own copy now.
        vertices = null;
        indices = null;
        uploaded = true;
    }

    /**
     * Tests the bounding box against the camera frustum. The frustum is in
     * camera-relative space, so the box is offset by (worldOrigin - camera) first.
     */
    public boolean isVisible(FrustumIntersection frustum, Vector3d cameraPosition) {
        float offsetX = (float) (worldOrigin.x - cameraPosition.x);
        float offsetY = (float) (worldOrigin.y - cameraPosition.y);
        float offsetZ = (float) (worldOrigin.z - cameraPosition.z);

        return frustum.testAab(
                offsetX + minX, offsetY + minY, offsetZ + minZ,
                offsetX + maxX, offsetY + maxY, offsetZ + maxZ
        );
    }

    /**
     * Draws the mesh. The tile shader must already be bound.
     *
     * @param offsetLocation Location of the shader's "offset" uniform.
     */
    public void draw(int offsetLocation, Vector3d cameraPosition) {
        if (!uploaded) {
            return;
        }

        glUniform3f(
                offsetLocation,
                (float) (worldOrigin.x - cameraPosition.x),
                (float) (worldOrigin.y - cameraPosition.y),
                (float) (worldOrigin.z - cameraPosition.z)
        );

        glBindVertexArray(vaoId);
        glDrawElements(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT, 0);
    }

    public void delete() {
        if (!uploaded) {
            return;
        }
        glDeleteVertexArrays(vaoId);
        glDeleteBuffers(vboId);
        glDeleteBuffers(eboId);
        uploaded = false;
    }

    /**
     * Accumulates way geometry into one mesh. Used on a single worker thread.
     */
    public static class Builder {

        private final Vector3d worldOrigin;

        private float[] vertices = new float[4096];
        private int vertexFloatCount = 0;
        private int[] indices = new int[4096];
        private int indexCount = 0;
        private int wayCount = 0;

        private float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        private float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;

        public Builder(Vector3d worldOrigin) {
            this.worldOrigin = new Vector3d(worldOrigin);
        }

        /**
         * Appends one way's geometry.
         *
         * @param positions x, y, z triples relative to this builder's world origin.
         * @param wayIndices Triangle indices into positions.
         */
        public void add(float[] positions, int[] wayIndices, float r, float g, float b) {
            int baseVertex = vertexFloatCount / FLOATS_PER_VERTEX;
            int vertexCount = positions.length / 3;

            vertices = ensureCapacity(vertices, vertexFloatCount + vertexCount * FLOATS_PER_VERTEX);
            for (int i = 0; i < vertexCount; i++) {
                float x = positions[i * 3];
                float y = positions[i * 3 + 1];
                float z = positions[i * 3 + 2];

                vertices[vertexFloatCount++] = x;
                vertices[vertexFloatCount++] = y;
                vertices[vertexFloatCount++] = z;
                vertices[vertexFloatCount++] = r;
                vertices[vertexFloatCount++] = g;
                vertices[vertexFloatCount++] = b;

                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                minZ = Math.min(minZ, z);
                maxX = Math.max(maxX, x);
                maxY = Math.max(maxY, y);
                maxZ = Math.max(maxZ, z);
            }

            indices = ensureCapacity(indices, indexCount + wayIndices.length);
            for (int index : wayIndices) {
                indices[indexCount++] = baseVertex + index;
            }

            wayCount++;
        }

        public int wayCount() {
            return wayCount;
        }

        public boolean isEmpty() {
            return indexCount == 0;
        }

        public TileMesh build() {
            return new TileMesh(
                    worldOrigin,
                    Arrays.copyOf(vertices, vertexFloatCount),
                    Arrays.copyOf(indices, indexCount),
                    new float[]{minX, minY, minZ, maxX, maxY, maxZ}
            );
        }

        private static float[] ensureCapacity(float[] array, int required) {
            return required <= array.length ? array : Arrays.copyOf(array, Math.max(required, array.length * 2));
        }

        private static int[] ensureCapacity(int[] array, int required) {
            return required <= array.length ? array : Arrays.copyOf(array, Math.max(required, array.length * 2));
        }
    }
}
