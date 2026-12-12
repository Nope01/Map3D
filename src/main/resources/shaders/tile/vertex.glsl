#version 330 core
layout (location = 0) in vec3 aPos;
layout (location = 1) in vec3 aColor;

uniform mat4 view;
uniform mat4 projection;
// Tile origin minus camera position: places the tile in camera-relative space.
uniform vec3 offset;

out vec3 color;

void main()
{
    color = aColor;
    gl_Position = projection * view * vec4(aPos + offset, 1.0);
}
