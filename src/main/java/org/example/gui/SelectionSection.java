package org.example.gui;

import imgui.ImGui;
import imgui.flag.ImGuiTableFlags;
import org.example.database.Node;
import org.example.database.Way;
import org.example.selection.WayInfo;
import org.example.selection.WaySelection;

import java.util.Map;

/** Details of the hovered and selected ways. */
public class SelectionSection implements GuiSection {

    private final WaySelection selection;

    public SelectionSection(WaySelection selection) {
        this.selection = selection;
    }

    @Override
    public String title() {
        return "Selected way";
    }

    @Override
    public void draw() {
        WayInfo hovered = selection.getHovered();
        ImGui.textDisabled("Hovering: " + (hovered == null ? "nothing" : "way " + hovered.wayId()));

        WayInfo selected = selection.getSelected();
        if (selected == null) {
            ImGui.text("Click a way on the map to select it.");
            return;
        }

        ImGui.text("Way " + selected.wayId());
        ImGui.text((selected.closed() ? "Polygon" : "Line") + ", " + selected.nodeCount() + " nodes, tile "
                + selected.tile().x() + ", " + selected.tile().y());

        if (ImGui.beginTable("tags", 2, ImGuiTableFlags.Borders | ImGuiTableFlags.RowBg)) {
            ImGui.tableSetupColumn("Key");
            ImGui.tableSetupColumn("Value");
            ImGui.tableHeadersRow();
            for (Map.Entry<String, String> tag : selected.tags().entrySet()) {
                ImGui.tableNextRow();
                ImGui.tableNextColumn();
                ImGui.text(tag.getKey());
                ImGui.tableNextColumn();
                ImGui.textWrapped(tag.getValue());
            }
            ImGui.endTable();
        }

        Way details = selection.getSelectedDetails();
        if (details == null || details.nodes.isEmpty()) {
            ImGui.textDisabled("Loading node details...");
            return;
        }
        Node first = details.nodes.getFirst();
        Node last = details.nodes.getLast();
        ImGui.text(String.format("First node: %.7f, %.7f", first.lat, first.lon));
        ImGui.text(String.format("Last node:  %.7f, %.7f", last.lat, last.lon));
    }
}
