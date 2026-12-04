#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;
#ifdef HAND
uniform sampler2D DepthSampler;
#endif

layout(std140) uniform ColorGradingData {
    vec3 Balance;
    float Tonemap;
    vec3 Lift;
    float Brightness;
    vec3 Gamma;
    float Contrast;
    vec3 Gain;
    float Saturation;
    vec2 Hue;
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

vec3 filmic(vec3 x) {
    return x * (2.51 * x + 0.03) / (x * (2.43 * x + 0.59) + 0.14);
}

void main() {
    ivec2 pixel = ivec2(texCoord * vec2(textureSize(InSampler, 0)));
#ifdef HAND
    if (texelFetch(DepthSampler, pixel, 0).r == 0.0) {
        discard;
    }
#endif
    vec4 texel = texelFetch(InSampler, pixel, 0);

    vec3 color = pow(texel.rgb, vec3(2.2)) * Balance;
    if (Tonemap > 0.0) {
        color = filmic(color * 0.6) / filmic(vec3(0.6));
    }
    color = pow(color, vec3(1.0 / 2.2));

    color = pow(max(color + Lift * (1.0 - color), 0.0), Gamma) * Gain;
    color = (color - 0.5) * Contrast + 0.5 + Brightness;
    color = mix(vec3(dot(color, vec3(0.2126, 0.7152, 0.0722))), color, Saturation);

    vec2 iq = vec2(dot(color, vec3(0.596, -0.274, -0.322)), dot(color, vec3(0.211, -0.523, 0.312)));
    vec2 shift = vec2(iq.x * Hue.x - iq.y * Hue.y, iq.x * Hue.y + iq.y * Hue.x);
    color += shift.x * vec3(0.956, -0.272, -1.106) + shift.y * vec3(0.621, -0.647, 1.703);

    fragColor = vec4(clamp(color, 0.0, 1.0), texel.a);
}
