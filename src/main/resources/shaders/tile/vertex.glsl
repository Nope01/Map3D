#version 330 core
layout (location = 0) in vec3 aPos;
layout (location = 1) in vec3 aColor;
layout (location = 2) in uint aPickId;

uniform mat4 view;
uniform mat4 projection;
// Tile origin minus camera position: places the tile in camera-relative space.
uniform vec3 offset;

// Pick IDs of the hovered and selected ways (0 = none).
uniform uint hoveredId;
uniform uint selectedId;

const vec3 SELECTED_COLOR = vec3(1.0, 0.75, 0.1);
const vec3 SELECTED_HOVERED_COLOR = vec3(1.0, 0.9, 0.5);
const float HOVER_BRIGHTEN = 0.5;

out vec3 color;

void main()
{
    bool isSelected = aPickId != 0u && aPickId == selectedId;
    bool isHovered = aPickId != 0u && aPickId == hoveredId;

    if (isSelected && isHovered) {
        color = SELECTED_HOVERED_COLOR;
    } else if (isSelected) {
        color = SELECTED_COLOR;
    } else if (isHovered) {
        // Keep the way's own colour so its type is still recognisable.
        color = mix(aColor, vec3(1.0), HOVER_BRIGHTEN);
    } else {
        color = aColor;
    }

    gl_Position = projection * view * vec4(aPos + offset, 1.0);
}
