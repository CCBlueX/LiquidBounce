#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;
layout(location = 3) in vec3 Normal;

layout(location = 0) out vec4 vColor;
layout(location = 1) out vec3 vViewPos;
layout(location = 2) out vec3 vNormal;
layout(location = 3) out float vReflectivity;

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * viewPos;
    vColor = Color;
    vViewPos = viewPos.xyz;
    vNormal = mat3(ModelViewMat) * Normal;
    vReflectivity = UV0.x;
}
