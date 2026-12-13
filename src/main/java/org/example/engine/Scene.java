package org.example.engine;

import org.example.config.AppConfig;
import org.example.render.PickBuffer;
import org.example.render.ShaderProgramCache;
import org.example.render.TileMesh;
import org.example.tiles.TagFilter;
import org.example.selection.WayInfo;
import org.example.selection.WaySelection;
import org.example.tiles.TileLoader;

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
    // Loads tiles and owns their batched meshes (one draw call per mesh).
    TileLoader tileLoader;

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
    // Set each frame from the GUI: while it has the mouse or keyboard, the map ignores them.
    private boolean guiHasMouse;
    private boolean guiHasKeyboard;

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
        camera = new Camera(width, height, window);
        camera.moveTo(AppConfig.START_LAT, AppConfig.START_LON, AppConfig.START_ALTITUDE);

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
        // Starts with the filters from MAP_DEFAULT_TAGS; the GUI can change them.
        tileLoader = new TileLoader(TagFilter.parseList(AppConfig.MAP_DEFAULT_TAGS));
    }

    /** Tells the scene whether the GUI is using the mouse and keyboard this frame. */
    public void setGuiCapture(boolean mouse, boolean keyboard) {
        guiHasMouse = mouse;
        guiHasKeyboard = keyboard;
    }

    public void update(float deltaTime) {
        camera.update(deltaTime, !guiHasMouse, !guiHasKeyboard);

        // Queue tiles that came into range, then apply any work the workers finished.
        tileLoader.update(camera.getPosition());
        tileLoader.processResults();
    }

    public void render() {
        Vector3d cameraPosition = camera.getPosition();

        // Frustum in camera-relative space (the view matrix is rotation-only).
        camera.getProjectionMatrix().mul(camera.getViewMatrix(), projectionView);
        frustum.set(projectionView);

        visibleMeshes.clear();
        for (TileMesh mesh : tileLoader.getMeshes()) {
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
        // Over the GUI the cursor isn't pointing at the map.
        boolean cursorInWindow = !guiHasMouse && windowWidth[0] > 0 && windowHeight[0] > 0;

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
        return tileLoader.getMeshes().size();
    }

    public void cleanup() {
        // Also frees the tile meshes.
        tileLoader.shutdown();
        selection.shutdown();
        pickBuffer.delete();
    }

}
