package org.example;

import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLDebugMessageCallback;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.glfw.GLFW.GLFW_OPENGL_CORE_PROFILE;
import static org.lwjgl.glfw.GLFW.GLFW_OPENGL_PROFILE;
import static org.lwjgl.glfw.GLFW.glfwInit;
import static org.lwjgl.glfw.GLFW.glfwWindowHint;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL11.glViewport;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL43.glDebugMessageCallback;
import static org.lwjgl.opengl.GL43C.GL_DEBUG_OUTPUT;
import static org.lwjgl.system.MemoryUtil.NULL;

public class Engine {
    private long window;
    private long oldTime;
    private int width;
    private int height;
    private FloatBuffer matrixBuffer;

    private Scene scene;
    private ShaderProgramCache shaderProgramCache;

    public void startEngine() {
        init();
        loop();
        cleanup();
    }

    private void init() {
        System.out.println("Engine starting");

        // Initialize GLFW
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        if (!glfwInit()) {
            throw new IllegalStateException("Unable to initialize GLFW");
        }

        //Monitor size
        glfwWindowHint(GLFW_MAXIMIZED, GLFW_TRUE);
        GLFWVidMode vidmode = glfwGetVideoMode(glfwGetPrimaryMonitor());
        width = vidmode.width();
        height = vidmode.height();

        //Make a window
        glfwWindowHint(GLFW_RESIZABLE, GLFW_TRUE);
        window = glfwCreateWindow(width, height, "Map 3D", NULL, NULL);
        if (window == NULL) {
            glfwTerminate();
            throw new RuntimeException("Failed to create GLFW window");
        }

        glfwMakeContextCurrent(window);
        GL.createCapabilities();

        int[] arrWidth = new int[1];
        int[] arrHeight = new int[1];
        glfwGetFramebufferSize(window, arrWidth, arrHeight);
        width = arrWidth[0];
        height = arrHeight[0];

        // Set up OpenGL
        glEnable(GL_DEPTH_TEST);
        glClearColor(0.1f, 0.1f, 0.1f, 1.0f);

        glViewport(0, 0, width, height);
        matrixBuffer = BufferUtils.createFloatBuffer(16);

        shaderProgramCache = new ShaderProgramCache();
        scene = new Scene(width, height, shaderProgramCache, window);

        glfwSetFramebufferSizeCallback(window, (window, width, height) -> {
            if (width > 0 && height > 0) {
                glViewport(0, 0, width, height);
                // Keep the projection (and so the culling frustum) matching the window.
                scene.getCamera().resize(width, height);
            }
        });

    }

    private void loop() {
        IntBuffer widthBuf = BufferUtils.createIntBuffer(1);
        IntBuffer heightBuf = BufferUtils.createIntBuffer(1);

        long statsStartTime = System.currentTimeMillis();
        int framesSinceStats = 0;

        while (!glfwWindowShouldClose(window)) {
            glfwGetFramebufferSize(window, widthBuf, heightBuf);
            int width = widthBuf.get(0);
            int height = heightBuf.get(0);

            if (width <= 0 || height <= 0) {
                // Skip rendering if size is invalid (e.g., minimized)
                glfwPollEvents();
                continue;
            }

            glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
            long time = System.currentTimeMillis();
            float deltaTime = (time - oldTime) / 1000f;
            oldTime = time;

            scene.update(deltaTime);

            shaderProgramCache.getShaderMap().values().forEach(shader -> {
                // Set shader uniforms
                glUseProgram(shader);
                int projLoc = glGetUniformLocation(shader, "projection");
                glUniformMatrix4fv(projLoc, false, scene.getCamera().getProjectionMatrix().get(matrixBuffer)); matrixBuffer.rewind();
                int viewLoc = glGetUniformLocation(shader, "view");
                glUniformMatrix4fv(viewLoc, false, scene.getCamera().getViewMatrix().get(matrixBuffer)); matrixBuffer.rewind();
            });

            scene.render();

            glfwSwapBuffers(window);
            glfwPollEvents();

            // Once a second: FPS and how many meshes survived frustum culling.
            framesSinceStats++;
            long statsElapsed = time - statsStartTime;
            if (statsElapsed >= 1000) {
                float fps = framesSinceStats * 1000f / statsElapsed;
                glfwSetWindowTitle(window, String.format(
                        "Map 3D - %.0f FPS - meshes drawn %d / %d",
                        fps, scene.getMeshesDrawnLastFrame(), scene.getMeshCount()));
                statsStartTime = time;
                framesSinceStats = 0;
            }
        }
    }

    private void cleanup() {
        scene.cleanup();
        glfwDestroyWindow(window);
        glfwTerminate();
    }
}
