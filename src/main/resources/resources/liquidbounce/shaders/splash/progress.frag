#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

layout(std140) uniform SplashProgressData {
    vec4 u_Region;
    vec4 u_Bar;
    vec4 u_Accent;
    vec4 u_State;
};

float roundedRectDistance(vec2 point, vec2 halfSize, float radius) {
    vec2 q = abs(point) - halfSize + radius;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - radius;
}

float coverage(float distance) {
    return clamp(0.5 - distance, 0.0, 1.0);
}

void blend(inout vec4 destination, vec4 source) {
    destination = source * source.a + destination * (1.0 - source.a);
}

void main() {
    vec2 point = u_Region.xy + texCoord * u_Region.zw;
    vec2 trackCenter = vec2(u_Bar.x + u_Bar.z * 0.5, u_Bar.y);
    float radius = u_Bar.w * 0.5;
    float trackDistance = roundedRectDistance(point - trackCenter, vec2(u_Bar.z * 0.5, radius), radius);

    float progressWidth = max(u_Bar.w, u_Bar.z * clamp(u_State.y, 0.0, 1.0));
    vec2 progressPoint = point - vec2(u_Bar.x + progressWidth * 0.5, u_Bar.y);
    float progressDistance = roundedRectDistance(progressPoint, vec2(progressWidth * 0.5, radius), radius);
    float progressAlong = clamp(progressPoint.x / progressWidth + 0.5, 0.0, 1.0);
    vec4 gradient = vec4(mix(u_Accent.rgb, vec3(1.0), 0.44), mix(0.55, 1.0, progressAlong));

    float shadowMask = 0.5 - 0.5 * tanh(progressDistance / (u_Bar.w * 2.12132034));
    vec4 shadow = vec4(u_Accent.rgb, 0.7 * gradient.a * shadowMask);

    vec4 color = vec4(0.0);
    blend(color, vec4(1.0, 1.0, 1.0, 0.08 * coverage(trackDistance)));
    float stroke = coverage(trackDistance - 0.5) - coverage(trackDistance + 0.5);
    blend(color, vec4(1.0, 1.0, 1.0, 0.10 * stroke));
    blend(color, shadow);
    blend(color, vec4(gradient.rgb, gradient.a * coverage(progressDistance)));

    color *= smoothstep(0.0, 1.0, (u_State.x - 0.5) / 0.6);
    fragColor = vec4(color.rgb / max(color.a, 1.0e-5), color.a);
}
