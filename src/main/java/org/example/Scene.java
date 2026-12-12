package org.example;

import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.opengl.GL20.glGetUniformLocation;
import static org.lwjgl.opengl.GL20.glUseProgram;
import static org.lwjgl.opengl.GL30.glBindVertexArray;

public class Scene {

    ShaderProgramCache shaderProgramCache;
    long window;
    Camera camera;
    TileLoader tileLoader;

    // Batched map geometry, one draw call per mesh. Render thread only.
    List<TileMesh> tileMeshes = new ArrayList<>();
    // Individual objects (not used by the map tiles). Render thread only.
    List<Polygon> objects = new ArrayList<>();

    private int tileShader;
    private int tileOffsetLocation;

    private final FrustumIntersection frustum = new FrustumIntersection();
    private final Matrix4f projectionView = new Matrix4f();
    private int meshesDrawnLastFrame;

    public Scene(int width, int height, ShaderProgramCache shaderProgramCache, long window) {
        this.shaderProgramCache = shaderProgramCache;
        this.window = window;
        setupScene(width, height);
    }

    private void setupScene(int width, int height) {
        double lat = -33.814215364215464;
        double lon = 151.16991217659032;

        camera = new Camera(width, height, window);
        camera.moveTo(lat, lon, 4000);

        // Look the uniform up once instead of every draw.
        tileShader = shaderProgramCache.getShader("tile");
        tileOffsetLocation = glGetUniformLocation(tileShader, "offset");

        // Tiles around the camera are loaded on background threads from update().
        tileLoader = new TileLoader();
    }

    public void update(float deltaTime) {
        camera.update(deltaTime);

        // Queue tiles that came into range, then add any meshes the workers finished.
        tileLoader.update(camera.getPosition());
        tileLoader.drainReady(tileMeshes);

        for (Polygon polygon : objects) {
            polygon.update();
        }
    }

    public void render() {
        Vector3d cameraPosition = camera.getPosition();

        // Frustum in camera-relative space (the view matrix is rotation-only).
        camera.getProjectionMatrix().mul(camera.getViewMatrix(), projectionView);
        frustum.set(projectionView);

        glUseProgram(tileShader);
        int drawn = 0;
        for (TileMesh mesh : tileMeshes) {
            if (mesh.isVisible(frustum, cameraPosition)) {
                mesh.draw(tileOffsetLocation, cameraPosition);
                drawn++;
            }
        }
        glBindVertexArray(0);
        meshesDrawnLastFrame = drawn;

        for (Polygon polygon : objects) {
            polygon.render(camera);
        }
    }

    public Camera getCamera() {
        return camera;
    }

    public int getMeshesDrawnLastFrame() {
        return meshesDrawnLastFrame;
    }

    public int getMeshCount() {
        return tileMeshes.size();
    }

    public void cleanup() {
        tileLoader.shutdown();
        for (TileMesh mesh : tileMeshes) {
            mesh.delete();
        }
        tileMeshes.clear();
    }

}
