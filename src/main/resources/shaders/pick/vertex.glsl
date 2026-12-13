#version 330 core
layout (location = 0) in vec3 aPos;
layout (location = 2) in uint aPickId;

uniform mat4 view;
uniform mat4 projection;
uniform vec3 offset;

// flat: the ID must not be interpolated between vertices.
flat out uint pickId;

void main()
{
    pickId = aPickId;
    gl_Position = projection * view * vec4(aPos + offset, 1.0);
}
