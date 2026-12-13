package org.example.gui;

import imgui.ImGui;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiTreeNodeFlags;

import java.util.ArrayList;
import java.util.List;

/**
 * The app's main ImGui window. Holds a list of sections, each drawn under its
 * own collapsible header, in the order they were added.
 */
public class MainPanel {

    private static final String TITLE = "Map 3D";

    private final List<GuiSection> sections = new ArrayList<>();
    private final float scale;

    /** @param scale Display scale, used for the panel's initial position and size. */
    public MainPanel(float scale) {
        this.scale = scale;
    }

    public void addSection(GuiSection section) {
        sections.add(section);
    }

    public void draw() {
        // Initial placement only; the user can move and resize it afterwards.
        ImGui.setNextWindowPos(20 * scale, 20 * scale, ImGuiCond.FirstUseEver);
        ImGui.setNextWindowSize(380 * scale, 560 * scale, ImGuiCond.FirstUseEver);

        if (ImGui.begin(TITLE)) {
            for (GuiSection section : sections) {
                int flags = section.openByDefault() ? ImGuiTreeNodeFlags.DefaultOpen : 0;
                if (ImGui.collapsingHeader(section.title(), flags)) {
                    ImGui.pushID(section.title());
                    section.draw();
                    ImGui.popID();
                    ImGui.spacing();
                }
            }
        }
        ImGui.end();
    }
}
