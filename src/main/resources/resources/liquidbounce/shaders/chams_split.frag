#version 330
#extension GL_ARB_separate_shader_objects : require

#ifdef HIDDEN
#include <minecraft:dynamictransforms.glsl>
#endif

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

uniform sampler2D entityColor;
uniform sampler2D entityDepth;
uniform sampler2D sceneDepth;

void main() {
    vec4 color = textureLod(entityColor, texCoord, 0.0);
    if (color.a == 0.0) {
        discard;
    }

    bool hidden = textureLod(entityDepth, texCoord, 0.0).r <= textureLod(sceneDepth, texCoord, 0.0).r + 0.00001;
#ifdef HIDDEN
    if (!hidden) {
        discard;
    }
    fragColor = vec4(ColorModulator.rgb, ColorModulator.a * color.a);
#else
    if (hidden) {
        discard;
    }
    fragColor = color;
#endif
}
