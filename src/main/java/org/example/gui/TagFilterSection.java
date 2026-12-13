package org.example.gui;

import imgui.ImGui;
import imgui.flag.ImGuiColorEditFlags;
import imgui.type.ImString;
import org.example.style.WayStyle;
import org.example.style.WayStyles;
import org.example.tiles.TagCatalog;
import org.example.tiles.TagFilter;
import org.example.tiles.TileLoader;

import java.util.List;
import java.util.Locale;

/**
 * Chooses which ways are loaded on the map.
 *
 * Pick a key, then a value from those used with that key (or "any value"), and
 * press Add: loaded tiles fetch the new ways and later tiles include them. The
 * active filters are listed below, each with a button to remove it.
 */
public class TagFilterSection implements GuiSection {

    private static final String ANY_VALUE_LABEL = "* (any value)";

    private final TileLoader tileLoader;
    private final TagCatalog catalog;

    private final ImString keySearch = new ImString(64);
    private final ImString valueSearch = new ImString(64);
    private String selectedKey;
    // null = any value.
    private String selectedValue;
    private String message;

    public TagFilterSection(TileLoader tileLoader, TagCatalog catalog) {
        this.tileLoader = tileLoader;
        this.catalog = catalog;
    }

    @Override
    public String title() {
        return "Map features";
    }

    @Override
    public void draw() {
        if (catalog.keys().isEmpty()) {
            ImGui.textWrapped("No tag catalog found. Run: gradlew generateTagCatalog");
        } else {
            drawPicker();
        }

        ImGui.separator();
        drawActiveFilters();
    }

    private void drawPicker() {
        float labelSpace = ImGui.calcTextSize("Value").x + ImGui.getStyle().getItemInnerSpacingX() * 2;
        float comboWidth = ImGui.getContentRegionAvailX() - labelSpace;

        // Key dropdown, with a search box since there are hundreds of keys.
        ImGui.setNextItemWidth(comboWidth);
        if (ImGui.beginCombo("Key", selectedKey == null ? "Choose a key..." : selectedKey)) {
            if (ImGui.isWindowAppearing()) {
                ImGui.setKeyboardFocusHere();
            }
            ImGui.inputTextWithHint("##keySearch", "Search keys", keySearch);
            String search = keySearch.get().toLowerCase(Locale.ROOT);
            for (String key : catalog.keys()) {
                if (!search.isEmpty() && !key.toLowerCase(Locale.ROOT).contains(search)) {
                    continue;
                }
                boolean isSelected = key.equals(selectedKey);
                if (ImGui.selectable(key, isSelected)) {
                    if (!key.equals(selectedKey)) {
                        selectedKey = key;
                        selectedValue = null;
                        valueSearch.set("");
                    }
                    message = null;
                }
                if (isSelected) {
                    ImGui.setItemDefaultFocus();
                }
            }
            ImGui.endCombo();
        }

        // Value dropdown: only values seen with the chosen key, most common first.
        ImGui.beginDisabled(selectedKey == null);
        ImGui.setNextItemWidth(comboWidth);
        if (ImGui.beginCombo("Value", selectedValue == null ? ANY_VALUE_LABEL : selectedValue)) {
            if (ImGui.isWindowAppearing()) {
                ImGui.setKeyboardFocusHere();
            }
            ImGui.inputTextWithHint("##valueSearch", "Search values", valueSearch);
            String search = valueSearch.get().toLowerCase(Locale.ROOT);

            if (ImGui.selectable(ANY_VALUE_LABEL, selectedValue == null)) {
                selectedValue = null;
                message = null;
            }
            for (TagCatalog.ValueCount value : catalog.values(selectedKey)) {
                if (!search.isEmpty() && !value.value().toLowerCase(Locale.ROOT).contains(search)) {
                    continue;
                }
                boolean isSelected = value.value().equals(selectedValue);
                if (ImGui.selectable(value.value() + "  (" + value.count() + ")", isSelected)) {
                    selectedValue = value.value();
                    message = null;
                }
                if (isSelected) {
                    ImGui.setItemDefaultFocus();
                }
            }
            ImGui.endCombo();
        }
        ImGui.endDisabled();

        if (selectedKey != null) {
            TagFilter candidate = new TagFilter(selectedKey, selectedValue);
            String problem = tileLoader.canAdd(candidate);

            drawSwatch(candidate);
            ImGui.sameLine();
            ImGui.beginDisabled(problem != null);
            if (ImGui.button("Add " + candidate)) {
                tileLoader.addFilter(candidate);
                message = "Added " + candidate + "; loading...";
            }
            ImGui.endDisabled();
            if (problem != null) {
                ImGui.textDisabled(problem);
            }
        }

        if (message != null) {
            ImGui.textDisabled(message);
        }
    }

    private void drawActiveFilters() {
        List<TagFilter> filters = tileLoader.getFilters();
        if (filters.isEmpty()) {
            ImGui.text("Nothing shown. Add a feature above.");
            return;
        }
        ImGui.text("Showing:");

        TagFilter toRemove = null;
        for (TagFilter filter : filters) {
            ImGui.pushID(filter.toString());
            if (ImGui.smallButton("Remove")) {
                toRemove = filter;
            }
            ImGui.sameLine();
            drawSwatch(filter);
            ImGui.sameLine();
            ImGui.text(filter.toString());
            ImGui.popID();
        }

        // Outside the loop: removing changes the list being iterated.
        if (toRemove != null) {
            tileLoader.removeFilter(toRemove);
            message = "Removed " + toRemove + "; rebuilding tiles...";
        }
    }

    /** A small square in the filter's map colour (for key=*, the key's general colour). */
    private static void drawSwatch(TagFilter filter) {
        WayStyle style = WayStyles.of(filter.key(), filter.matchesAnyValue() ? "" : filter.value());
        float size = ImGui.getFrameHeight() * 0.75f;
        ImGui.colorButton("##swatch", style.r(), style.g(), style.b(), 1.0f,
                ImGuiColorEditFlags.NoTooltip, size, size);
    }
}
