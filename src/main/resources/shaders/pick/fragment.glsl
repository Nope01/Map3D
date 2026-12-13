#version 330 core
flat in uint pickId;

// Written to an unsigned integer (GL_R32UI) texture.
out uint FragPickId;

void main()
{
    FragPickId = pickId;
}
