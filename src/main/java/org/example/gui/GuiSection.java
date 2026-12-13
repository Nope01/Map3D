package org.example.gui;

/**
 * A block of UI shown in the main panel under a collapsible header.
 * Implement this and register it with MainPanel.addSection to add new UI.
 */
public interface GuiSection {

    /** Header text shown in the main panel. */
    String title();

    /** Draws the section's widgets with ImGui calls. Called every frame while open. */
    void draw();

    /** Whether the section starts expanded. */
    default boolean openByDefault() {
        return true;
    }
}
