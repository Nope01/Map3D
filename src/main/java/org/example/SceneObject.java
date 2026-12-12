package org.example;

import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.glGenBuffers;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.glBindVertexArray;
import static org.lwjgl.opengl.GL30.glGenVertexArrays;

public abstract class SceneObject {

    protected String id;
    protected ShaderProgramCache shaderProgramCache;
    protected int shaderProgram;

    protected transient int vaoId, vboId;
    // True once the geometry has been sent to the GPU (render thread only).
    protected boolean uploaded = false;

    protected float[] verticesFloat;
    protected int[] indices;

    // Determines how this object is rendered.
    protected int drawModeOption = GL_TRIANGLES;

    protected Vector3f position;
    protected Vector3f rotation;
    protected Vector3f scale;
    protected Vector4f color;

    // Real world position (metres, Web Mercator) that vertices and position are relative to.
    protected Vector3d worldOrigin;

    protected Matrix4f localMatrix;
    protected Matrix4f worldMatrix;
    // Model matrix relative to the camera, rebuilt each render.
    private final Matrix4f cameraRelativeMatrix = new Matrix4f();
    private final float[] matrixArray = new float[16];

    public SceneObject(ShaderProgramCache shaderProgramCache) {

        position = new Vector3f(0, 0, 0);
        rotation = new Vector3f(0, 0, 0);
        scale = new Vector3f(1, 1, 1);
        worldOrigin = new Vector3d(0, 0, 0);
        color = new Vector4f(1.0f, 0.5f, 0.2f, 1.0f);

        localMatrix = new Matrix4f();
        worldMatrix = new Matrix4f();

        this.shaderProgramCache = shaderProgramCache;

        setShader("default");
    }

    public void update() {

        localMatrix.identity()
                .translate(position)
                .rotateX((float) Math.toRadians(rotation.x))
                .rotateY((float) Math.toRadians(rotation.y))
                .rotateZ((float) Math.toRadians(rotation.z))
                .scale(scale);

        worldMatrix.set(localMatrix);
    }

    public void render(Camera camera) {

        if (!uploaded) {
            return;
        }

        glUseProgram(shaderProgram);

        int vertexColorLoc = glGetUniformLocation(shaderProgram, "vertexColor");
        glUniform4f(vertexColorLoc, color.x, color.y, color.z, 1.0f);


        int modelLoc = glGetUniformLocation(shaderProgram, "model");

        // Offset from camera to object, computed in double precision so large
        // world coordinates cancel out before anything is converted to float.
        Vector3d cameraPos = camera.getPosition();
        cameraRelativeMatrix.translation(
                (float) (worldOrigin.x - cameraPos.x),
                (float) (worldOrigin.y - cameraPos.y),
                (float) (worldOrigin.z - cameraPos.z)
        ).mul(worldMatrix);

        glUniformMatrix4fv(
                modelLoc,
                false,
                cameraRelativeMatrix.get(matrixArray)
        );

        // Set OpenGL state based on the geometry type.
        //TODO: figure out why some geometry is cw and some is ccw
        if (drawModeOption == GL_TRIANGLES) {
//            glEnable(GL_CULL_FACE);
//            glCullFace(GL_BACK);
//            glFrontFace(GL_CW);
        } else {
            glDisable(GL_CULL_FACE);
        }

        glBindVertexArray(vaoId);

        glDrawElements(
                drawModeOption,
                indices.length,
                GL_UNSIGNED_INT,
                0
        );

        glBindVertexArray(0);
    }

    public void setShader(String shaderName) {
        this.shaderProgram = shaderProgramCache.getShader(shaderName);
    }

    /**
     * Sets the OpenGL primitive type used to render this object.
     *
     * Examples:
     * GL_TRIANGLES - filled polygons
     * GL_LINES     - individual line segments
     * GL_LINE_STRIP - connected line segments
     */
    public void setDrawModeOption(int drawModeOption) {
        this.drawModeOption = drawModeOption;
    }

    public int getDrawModeOption() {
        return drawModeOption;
    }

    /**
     * Sends the geometry to the GPU. Must be called on the thread that owns the GL context.
     */
    public void upload() {
        if (!uploaded) {
            bindGeometry();
        }
    }

    public boolean isUploaded() {
        return uploaded;
    }

    public void bindGeometry() {

        vaoId = glGenVertexArrays();

        glBindVertexArray(vaoId);

        ObjectUtils.bindVerticesList(verticesFloat);
        ObjectUtils.bindIndicesList(indices);

        glBindVertexArray(0);
        uploaded = true;
    }

    @Override
    public String toString() {

        StringBuilder stringBuilder = new StringBuilder();
        String newLine = System.lineSeparator();

        for (int i = 0; i < verticesFloat.length; i += 3) {

            stringBuilder.append(verticesFloat[i]).append(", ");
            stringBuilder.append(verticesFloat[i + 1]).append(", ");
            stringBuilder.append(verticesFloat[i + 2]);
            stringBuilder.append(newLine);
        }

        return stringBuilder.toString();
    }

    // Position setting

    public void setPosition(float x, float y, float z) {
        position.set(x, y, z);
    }

    public void setPosition(Vector3fc position) {
        this.position.set(position);
    }

    public void setWorldOrigin(double x, double y, double z) {
        worldOrigin.set(x, y, z);
    }

    public Vector3d getWorldOrigin() {
        return worldOrigin;
    }

    public void setColor(float r, float g, float b) {
        color.set(r, g, b, 1.0f);
    }
}