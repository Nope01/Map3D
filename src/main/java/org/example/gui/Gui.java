package org.example.gui;

import imgui.ImFontConfig;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.gl3.ImGuiImplGl3;
import imgui.glfw.ImGuiImplGlfw;

import static org.lwjgl.glfw.GLFW.glfwGetWindowContentScale;

/**
 * Owns Dear ImGui: its context, the GLFW input backend and the OpenGL renderer.
 *
 * Create it after any GLFW callbacks of our own are installed: the GLFW backend
 * chains to existing callbacks rather than replacing them.
 * All methods must be called on the render thread.
 */
public class Gui {

    private final ImGuiImplGlfw glfwBackend = new ImGuiImplGlfw();
    private final ImGuiImplGl3 glBackend = new ImGuiImplGl3();
    private static final float BASE_FONT_SIZE = 13.0f;

    private final MainPanel mainPanel;

    public Gui(long window) {
        ImGui.createContext();
        ImGuiIO io = ImGui.getIO();
        // Don't write imgui.ini into the working directory.
        io.setIniFilename(null);

        // Scale for high-DPI monitors (e.g. 1.5 at 150% Windows display scaling):
        // build the font at the scaled size so text stays sharp, and scale padding/spacing.
        float scale = contentScale(window);
        ImFontConfig fontConfig = new ImFontConfig();
        fontConfig.setSizePixels(BASE_FONT_SIZE * scale);
        io.getFonts().addFontDefault(fontConfig);
        fontConfig.destroy();
        ImGui.getStyle().scaleAllSizes(scale);
        mainPanel = new MainPanel(scale);

        glfwBackend.init(window, true);
        glBackend.init("#version 330 core");
    }

    public MainPanel getMainPanel() {
        return mainPanel;
    }

    /** True when the cursor is over GUI, so the map should ignore the mouse. */
    public boolean wantsMouse() {
        return ImGui.getIO().getWantCaptureMouse();
    }

    /** True while a GUI text field has focus, so the map should ignore the keyboard. */
    public boolean wantsKeyboard() {
        return ImGui.getIO().getWantCaptureKeyboard();
    }

    /** Builds this frame's UI. Call once per frame before render(). */
    public void buildFrame() {
        glBackend.newFrame();
        glfwBackend.newFrame();
        ImGui.newFrame();

        mainPanel.draw();

        ImGui.render();
    }

    /** Draws the UI over the scene. The backend saves and restores GL state. */
    public void render() {
        glBackend.renderDrawData(ImGui.getDrawData());
    }

    private static float contentScale(long window) {
        float[] scaleX = new float[1];
        float[] scaleY = new float[1];
        glfwGetWindowContentScale(window, scaleX, scaleY);
        return Math.max(1.0f, scaleX[0]);
    }

    public void dispose() {
        glBackend.shutdown();
        glfwBackend.shutdown();
        ImGui.destroyContext();
    }
}
