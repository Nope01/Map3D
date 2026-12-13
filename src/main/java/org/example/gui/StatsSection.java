package org.example.gui;

import imgui.ImGui;
import org.example.engine.Scene;
import org.example.geometry.Projection;
import org.joml.Vector3d;

import java.util.function.DoubleSupplier;

/** Frame rate, rendering counts and camera position. */
public class StatsSection implements GuiSection {

    private final Scene scene;
    private final DoubleSupplier fps;

    public StatsSection(Scene scene, DoubleSupplier fps) {
        this.scene = scene;
        this.fps = fps;
    }

    @Override
    public String title() {
        return "Stats";
    }

    @Override
    public void draw() {
        ImGui.text(String.format("FPS: %.0f", fps.getAsDouble()));
        ImGui.text(String.format("Meshes drawn: %d / %d", scene.getMeshesDrawnLastFrame(), scene.getMeshCount()));
        ImGui.text("Tiles loaded: " + scene.getTileLoader().getLoadedTileCount());

        Vector3d position = scene.getCamera().getPosition();
        ImGui.text(String.format("Camera: %.6f, %.6f",
                Projection.toLat(position.y), Projection.toLon(position.x)));
        ImGui.text(String.format("Altitude: %.0f m", position.z));
    }
}
