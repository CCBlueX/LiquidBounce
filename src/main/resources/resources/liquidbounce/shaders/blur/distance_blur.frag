#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

uniform sampler2D texture0;
uniform sampler2D sceneDepth;

layout(std140) uniform BlurKernelData {
    vec4 weightVecs[23];
    int kernelRadius;
};

layout(std140) uniform DistanceBlurData {
    vec4 tint;
    vec2 blurRange;
    float depthFar;
};

float getWeight(int idx) {
    vec4 v = weightVecs[idx / 4];
    int comp = idx - (idx / 4) * 4;
    if (comp == 0) return v.x;
    if (comp == 1) return v.y;
    if (comp == 2) return v.z;
    return v.w;
}

void main() {
    float depth = textureLod(sceneDepth, texCoord, 0.0).r;
    float near = 0.05;
    float viewDistance = near * depthFar / (depth * (depthFar - near) + near);
    float amount = smoothstep(0.0, 1.0, (viewDistance - blurRange.x) / max(blurRange.y - blurRange.x, 0.001));
    if (amount <= 0.0) {
        discard;
    }

    vec2 texelSize = vec2(1.0) / textureSize(texture0, 0).xy;
    vec3 blurred = vec3(0.0);
    for (int i = 0; i < kernelRadius * 2 + 1; i++) {
        float offset = float(i - kernelRadius);
        blurred += texture(texture0, texCoord + vec2(0.0, texelSize.y * offset)).rgb * getWeight(i);
    }

    fragColor = vec4(mix(blurred, tint.rgb, tint.a), amount);
}
