#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

uniform sampler2D Scene;

layout(location = 0) in vec4 vColor;
layout(location = 1) in vec3 vViewPos;
layout(location = 2) in vec3 vNormal;
layout(location = 3) in float vReflectivity;

layout(location = 0) out vec4 fragColor;

vec2 screenUv(vec3 viewPos) {
    vec4 clip = ProjMat * vec4(viewPos, 1.0);
    return clip.xy / clip.w * 0.5 + 0.5;
}

void main() {
    vec3 normal = normalize(vNormal);
    vec3 toEye = normalize(-vViewPos);
    vec3 reflected = reflect(-toEye, normal);

    vec2 uv = screenUv(vViewPos);
    vec2 bent = screenUv(vViewPos + reflected * length(vViewPos) * 0.1);
    vec3 scene = texture(Scene, clamp(uv + (bent - uv) * 3.0, 0.0, 1.0)).rgb;
    vec3 chrome = scene * scene * 1.6 + 0.08;

    float facing = max(dot(normal, toEye), 0.0);
    float fresnel = pow(1.0 - facing, 3.0);
    float highlight = pow(max(dot(reflected, normalize(vec3(-0.4, 0.8, 0.45))), 0.0), 40.0);

    vec3 color = mix(vColor.rgb * (0.3 + 0.7 * facing), chrome, vReflectivity);
    color = mix(color, vColor.rgb, fresnel) + highlight;
    fragColor = vec4(color, vColor.a) * ColorModulator;
}
