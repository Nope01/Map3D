package org.example;

import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL20.glGetUniformLocation;
import static org.lwjgl.opengl.GL20.glUseProgram;
import static org.lwjgl.opengl.GL30.glBindVertexArray;
import static org.lwjgl.opengl.GL30.glUniform1ui;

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
    private int tileHoveredIdLocation;
    private int tileSelectedIdLocation;

    private int pickShader;
    private int pickOffsetLocation;
    private PickBuffer pickBuffer;

    private final WaySelection selection = new WaySelection();
    // Set by the mouse callback, consumed in render() after the pick pass.
    private boolean clickPending;

    private final FrustumIntersection frustum = new FrustumIntersection();
    private final Matrix4f projectionView = new Matrix4f();
    private final List<TileMesh> visibleMeshes = new ArrayList<>();
    private int meshesDrawnLastFrame;

    private final double[] cursorX = new double[1];
    private final double[] cursorY = new double[1];
    private final int[] windowWidth = new int[1];
    private final int[] windowHeight = new int[1];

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

        // Look uniforms up once instead of every draw.
        tileShader = shaderProgramCache.getShader("tile");
        tileOffsetLocation = glGetUniformLocation(tileShader, "offset");
        tileHoveredIdLocation = glGetUniformLocation(tileShader, "hoveredId");
        tileSelectedIdLocation = glGetUniformLocation(tileShader, "selectedId");

        pickShader = shaderProgramCache.getShader("pick");
        pickOffsetLocation = glGetUniformLocation(pickShader, "offset");
        pickBuffer = new PickBuffer(width, height);

        // Left click selects whatever is under the cursor (empty ground clears it).
        // GLFW calls this from glfwPollEvents on the render thread.
        glfwSetMouseButtonCallback(window, (win, button, action, mods) -> {
            if (button == GLFW_MOUSE_BUTTON_LEFT && action == GLFW_PRESS) {
                clickPending = true;
            }
        });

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

        visibleMeshes.clear();
        for (TileMesh mesh : tileMeshes) {
            if (mesh.isVisible(frustum, cameraPosition)) {
                visibleMeshes.add(mesh);
            }
        }

        updateHoverAndSelection(cameraPosition);

        // Main pass, with hovered/selected ways highlighted by the shader.
        glUseProgram(tileShader);
        glUniform1ui(tileHoveredIdLocation, selection.getHoveredPickId());
        glUniform1ui(tileSelectedIdLocation, selection.getSelectedPickId());
        for (TileMesh mesh : visibleMeshes) {
            mesh.draw(tileOffsetLocation, cameraPosition);
        }
        glBindVertexArray(0);
        meshesDrawnLastFrame = visibleMeshes.size();

        for (Polygon polygon : objects) {
            polygon.render(camera);
        }
    }

    /**
     * Pick pass: draws pick IDs for the pixel under the cursor and reads back
     * which loaded way is there. Then applies any pending click.
     */
    private void updateHoverAndSelection(Vector3d cameraPosition) {
        int pickedId = 0;

        // Cursor position is in window coordinates; the framebuffer may be larger (high DPI).
        glfwGetCursorPos(window, cursorX, cursorY);
        glfwGetWindowSize(window, windowWidth, windowHeight);
        boolean cursorInWindow = windowWidth[0] > 0 && windowHeight[0] > 0;

        if (cursorInWindow) {
            int pixelX = (int) (cursorX[0] * pickBuffer.getWidth() / windowWidth[0]);
            // OpenGL's origin is bottom left, GLFW's is top left.
            int pixelY = pickBuffer.getHeight() - 1
                    - (int) (cursorY[0] * pickBuffer.getHeight() / windowHeight[0]);
            cursorInWindow = pickBuffer.contains(pixelX, pixelY);

            if (cursorInWindow) {
                pickBuffer.begin(pixelX, pixelY);
                glUseProgram(pickShader);
                for (TileMesh mesh : visibleMeshes) {
                    mesh.draw(pickOffsetLocation, cameraPosition);
                }
                glBindVertexArray(0);
                pickedId = pickBuffer.end();
            }
        }

        WayInfo hovered = tileLoader.getWayByPickId(pickedId);
        selection.setHovered(hovered);

        if (clickPending) {
            clickPending = false;
            if (cursorInWindow) {
                selection.select(hovered);
            }
        }
    }

    public void resize(int width, int height) {
        camera.resize(width, height);
        pickBuffer.resize(width, height);
    }

    public Camera getCamera() {
        return camera;
    }

    /** The currently hovered and selected ways, for use by a GUI. */
    public WaySelection getSelection() {
        return selection;
    }

    public TileLoader getTileLoader() {
        return tileLoader;
    }

    public int getMeshesDrawnLastFrame() {
        return meshesDrawnLastFrame;
    }

    public int getMeshCount() {
        return tileMeshes.size();
    }

    public void cleanup() {
        tileLoader.shutdown();
        selection.shutdown();
        for (TileMesh mesh : tileMeshes) {
            mesh.delete();
        }
        tileMeshes.clear();
        pickBuffer.delete();
    }

}
