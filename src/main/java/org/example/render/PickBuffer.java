package org.example.render;

import org.lwjgl.BufferUtils;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL30.*;

/**
 * Off-screen framebuffer holding the pick ID of the way drawn at each pixel.
 *
 * Usage each frame: begin(x, y), draw visible meshes with the pick shader, then end()
 * returns the pick ID at (x, y), or 0 for empty ground. Only that one pixel is cleared
 * and rasterised (scissor test), so the pass is very cheap on the GPU.
 */
public class PickBuffer {

    private int framebufferId;
    private int colorTextureId;
    private int depthBufferId;
    private int width;
    private int height;

    private final int[] clearValue = {0, 0, 0, 0};
    private final IntBuffer readBuffer = BufferUtils.createIntBuffer(1);
    private int pickX;
    private int pickY;

    public PickBuffer(int width, int height) {
        create(width, height);
    }

    private void create(int width, int height) {
        this.width = width;
        this.height = height;

        framebufferId = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, framebufferId);

        // One unsigned integer per pixel: the pick ID.
        colorTextureId = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, colorTextureId);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_R32UI, width, height, 0,
                GL_RED_INTEGER, GL_UNSIGNED_INT, (ByteBuffer) null);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, colorTextureId, 0);
        glBindTexture(GL_TEXTURE_2D, 0);

        // Depth, so the picked way is the one drawn on top, same as on screen.
        depthBufferId = glGenRenderbuffers();
        glBindRenderbuffer(GL_RENDERBUFFER, depthBufferId);
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, width, height);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depthBufferId);
        glBindRenderbuffer(GL_RENDERBUFFER, 0);

        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            System.err.println("Pick framebuffer is incomplete");
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
    }

    /** Recreates the buffer if the window size changed. */
    public void resize(int width, int height) {
        if (width == this.width && height == this.height) {
            return;
        }
        delete();
        create(width, height);
    }

    public boolean contains(int x, int y) {
        return x >= 0 && y >= 0 && x < width && y < height;
    }

    /**
     * Binds the buffer and clears the pixel at (x, y). Coordinates are framebuffer
     * pixels with the origin at the bottom left (OpenGL convention).
     */
    public void begin(int x, int y) {
        pickX = x;
        pickY = y;

        glBindFramebuffer(GL_FRAMEBUFFER, framebufferId);
        glViewport(0, 0, width, height);
        glEnable(GL_SCISSOR_TEST);
        glScissor(x, y, 1, 1);

        glClearBufferuiv(GL_COLOR, 0, clearValue);
        glClear(GL_DEPTH_BUFFER_BIT);
    }

    /**
     * Reads the pick ID at the pixel given to begin() and restores the screen framebuffer.
     * Note: glReadPixels waits for the GPU to finish this pass (a small sync each frame).
     */
    public int end() {
        readBuffer.clear();
        glReadPixels(pickX, pickY, 1, 1, GL_RED_INTEGER, GL_UNSIGNED_INT, readBuffer);

        glDisable(GL_SCISSOR_TEST);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        return readBuffer.get(0);
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public void delete() {
        glDeleteFramebuffers(framebufferId);
        glDeleteTextures(colorTextureId);
        glDeleteRenderbuffers(depthBufferId);
    }
}
