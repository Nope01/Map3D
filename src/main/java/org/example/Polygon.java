package org.example;

import org.example.database.Way;
import org.example.OSMWayRenderer.*;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayList;

import java.util.List;

import static org.lwjgl.opengl.GL11.*;

public class Polygon extends SceneObject {

    public WayType type;


    public Polygon(ShaderProgramCache shaderProgramCache, Way way) {
        super(shaderProgramCache);
        List<Vector3d> worldNodes = way.wayVectors();

        // Anchor the polygon at its first node's real world position and store
        // vertices relative to it, so they stay small enough for float precision.
        if (!worldNodes.isEmpty()) {
            worldOrigin.set(worldNodes.getFirst());
        }
        List<Vector3f> nodes = new ArrayList<>(worldNodes.size());
        for (Vector3d node : worldNodes) {
            nodes.add(new Vector3f(
                    (float) (node.x - worldOrigin.x),
                    (float) (node.y - worldOrigin.y),
                    (float) (node.z - worldOrigin.z)
            ));
        }
        boolean closed = isClosedWay(nodes);

        OSMWayRenderer.WayGeometry geometry =
                OSMWayRenderer.createGeometry(nodes, closed);

        this.verticesFloat = geometry.vertices;
        this.indices = geometry.indices;
        this.type = geometry.type;

        configureDrawMode();
        // No GL calls here: this constructor may run on a worker thread.
        // Call upload() on the render thread before the polygon is drawn.
    }
    public Polygon(ShaderProgramCache shaderProgramCache, String wayID) {
        this(shaderProgramCache, new Way(wayID));
    }

    public Polygon(
            ShaderProgramCache shaderProgramCache,
            float[] verticesFloat,
            int[] indices
    ) {
        this(
                shaderProgramCache,
                verticesFloat,
                indices,
                WayType.POLYGON
        );
    }


    public Polygon(
            ShaderProgramCache shaderProgramCache,
            float[] verticesFloat,
            int[] indices,
            WayType type
    ) {
        super(shaderProgramCache);

        this.verticesFloat = verticesFloat;
        this.indices = indices;
        this.type = type;

        configureDrawMode();
    }


    private void configureDrawMode() {

        switch (type) {

            case POLYGON:
                setDrawModeOption(GL_TRIANGLES);
                break;

            case LINE:
                setDrawModeOption(GL_LINES);
                break;

            default:
                throw new IllegalArgumentException(
                        "Unsupported geometry type: " + type
                );
        }
    }


    private boolean isClosedWay(List<Vector3f> nodes) {

        if (nodes == null || nodes.size() < 4) {
            return false;
        }

        Vector3f first = nodes.getFirst();
        Vector3f last = nodes.getLast();

        return first.x == last.x && first.y == last.y;
    }

    @Override
    public void update() {
        super.update();
    }

    @Override
    public void render(Camera camera) {
        super.render(camera);
    }
}