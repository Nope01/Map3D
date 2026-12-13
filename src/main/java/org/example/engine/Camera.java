package org.example.engine;

import org.example.geometry.Projection;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3d;
import org.joml.Vector3f;

import static org.lwjgl.glfw.GLFW.*;

/**
 * Free-flying camera. Controls: WASD move, Q/E up/down, arrow keys rotate,
 * middle mouse drag pans.
 *
 * The position is kept in double-precision world metres (Web Mercator). The view
 * matrix is rotation-only: geometry is drawn relative to the camera, so large world
 * coordinates never reach the GPU.
 */
public class Camera {

    private static final float FOV = (float) Math.toRadians(60.0f);
    // 10 m keeps depth precision ~0.1 m at 4000 m altitude, so map layers 1 m apart never z-fight.
    private static final float Z_NEAR = 10f;
    private static final float Z_FAR = 10000.f;

    private static final float MOVE_SPEED = 8.0f;
    private static final float ROTATE_SPEED = 1.0f;
    private static final float PAN_SENSITIVITY = 1.0f;

    private final long window;

    private final Vector3d position = new Vector3d();
    private final Vector2f rotation = new Vector2f();
    private final Matrix4f viewMatrix = new Matrix4f();
    private final Matrix4f projectionMatrix = new Matrix4f();

    // Scratch vectors for movement.
    private final Vector3f up = new Vector3f();
    private final Vector3f direction = new Vector3f();
    private final Vector3f right = new Vector3f();

    private final Vector2f lastMousePos = new Vector2f();
    private final double[] cursorX = new double[1];
    private final double[] cursorY = new double[1];

    public Camera(int width, int height, long window) {
        this.window = window;
        resize(width, height);

        glfwGetCursorPos(window, cursorX, cursorY);
        lastMousePos.set((float) cursorX[0], (float) cursorY[0]);
        recalculate();
    }

    /**
     * @param mouseEnabled    False while the GUI has the mouse (no panning).
     * @param keyboardEnabled False while the GUI has the keyboard (typing in a text box).
     */
    public void update(float deltaTime, boolean mouseEnabled, boolean keyboardEnabled) {
        glfwGetCursorPos(window, cursorX, cursorY);
        float mouseDeltaX = (float) cursorX[0] - lastMousePos.x;
        float mouseDeltaY = (float) cursorY[0] - lastMousePos.y;
        lastMousePos.set((float) cursorX[0], (float) cursorY[0]);

        if (keyboardEnabled) {
            updateKeyboard();
        }

        // Middle click pan
        if (mouseEnabled && glfwGetMouseButton(window, GLFW_MOUSE_BUTTON_MIDDLE) == GLFW_PRESS) {
            moveUp(mouseDeltaY * PAN_SENSITIVITY);
            moveLeft(mouseDeltaX * PAN_SENSITIVITY);
        }
        recalculate();
    }

    private void updateKeyboard() {
        // Keyboard movement
        if (isKeyPressed(GLFW_KEY_W)) moveForward(MOVE_SPEED);
        if (isKeyPressed(GLFW_KEY_S)) moveBackwards(MOVE_SPEED);
        if (isKeyPressed(GLFW_KEY_A)) moveLeft(MOVE_SPEED);
        if (isKeyPressed(GLFW_KEY_D)) moveRight(MOVE_SPEED);
        if (isKeyPressed(GLFW_KEY_Q)) moveUp(MOVE_SPEED);
        if (isKeyPressed(GLFW_KEY_E)) moveDown(MOVE_SPEED);

        // Keyboard rotation
        if (isKeyPressed(GLFW_KEY_UP)) rotation.x -= ROTATE_SPEED;
        if (isKeyPressed(GLFW_KEY_DOWN)) rotation.x += ROTATE_SPEED;
        if (isKeyPressed(GLFW_KEY_LEFT)) rotation.y += ROTATE_SPEED;
        if (isKeyPressed(GLFW_KEY_RIGHT)) rotation.y -= ROTATE_SPEED;
    }

    public void resize(int width, int height) {
        float aspectRatio = (float) width / height;
        projectionMatrix.setPerspective(FOV, aspectRatio, Z_NEAR, Z_FAR);
    }

    /**
     * Moves the camera above the given real-world coordinates.
     *
     * @param altitude Height above the map in metres.
     */
    public void moveTo(double lat, double lon, double altitude) {
        Projection.toWorld(lat, lon, position);
        position.z = altitude;
        recalculate();
    }

    public Matrix4f getViewMatrix() {
        return viewMatrix;
    }

    public Matrix4f getProjectionMatrix() {
        return projectionMatrix;
    }

    public Vector3d getPosition() {
        return position;
    }

    private boolean isKeyPressed(int key) {
        return glfwGetKey(window, key) == GLFW_PRESS;
    }

    private void recalculate() {
        // Rotation only: the camera sits at the origin of camera-relative space.
        // Geometry is offset by (its world origin - camera position) when drawn.
        viewMatrix.identity()
                .rotateX(rotation.x)
                .rotateY(rotation.y);
    }

    private void moveForward(float distance) {
        viewMatrix.positiveZ(direction).negate().mul(distance);
        position.add(direction);
        recalculate();
    }

    private void moveBackwards(float distance) {
        viewMatrix.positiveZ(direction).negate().mul(distance);
        position.sub(direction);
        recalculate();
    }

    private void moveLeft(float distance) {
        viewMatrix.positiveX(right).mul(distance);
        position.sub(right);
        recalculate();
    }

    private void moveRight(float distance) {
        viewMatrix.positiveX(right).mul(distance);
        position.add(right);
        recalculate();
    }

    private void moveUp(float distance) {
        viewMatrix.positiveY(up).mul(distance);
        position.add(up);
        recalculate();
    }

    private void moveDown(float distance) {
        viewMatrix.positiveY(up).mul(distance);
        position.sub(up);
        recalculate();
    }
}
