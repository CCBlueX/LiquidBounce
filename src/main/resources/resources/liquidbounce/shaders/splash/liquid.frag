#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

layout(std140) uniform SplashLiquidData {
    float u_Time;
    float u_Aspect;
    vec4 u_Accent;
    vec4 u_Background;
};

const float PI = 3.14159265;

float wave(vec2 p, float t) {
    return sin(p.x * 2.6 + t * 0.9) * 0.035
         + sin(p.x * 5.1 - t * 1.4 + p.y * 1.7) * 0.022
         + sin(p.x * 9.3 + t * 2.1 + p.y * 2.3) * 0.011;
}

float surfaceHeight(float x, float t) {
    return 0.42
         + sin(x * 2.2 + t * 0.85) * 0.085
         + sin(x * 4.7 - t * 1.25 + 0.7) * 0.045
         + sin(x * 9.6 + t * 1.9 + 1.9) * 0.022;
}

void main() {
    vec2 p = vec2((texCoord.x - 0.5) * u_Aspect, texCoord.y - 0.5);

    float x = texCoord.x * u_Aspect;
    float top = 0.5 - surfaceHeight(x, u_Time);
    float bodyTop = 0.5 - surfaceHeight(x * 0.85 + 0.3, u_Time * 0.75 + 1.7) - 0.045;

    float face = top + 0.012;
    float d = p.y + 0.5 - face;

    vec3 col = u_Background.rgb;
    col += (u_Accent.rgb - col) * 0.16 * smoothstep(0.6, 0.0, abs(p.y - (top - 0.5) + 0.06));
    col += u_Accent.rgb * 0.05 * smoothstep(-0.2, -0.6, p.y);

    float body = smoothstep(0.0, 0.05, d);
    vec3 liquid = mix(u_Accent.rgb * 0.62, u_Background.rgb * 0.85, smoothstep(0.0, 0.55, d + 0.02));
    liquid = mix(liquid, u_Accent.rgb * 0.9, 0.35 * smoothstep(0.0, 0.12, d));
    col = mix(col, liquid, body);

    float foam = smoothstep(0.06, 0.0, abs(d - 0.018));
    col = mix(col, u_Accent.rgb * 1.15 + vec3(0.06), foam * 0.7);

    float depth = clamp((p.y + 0.5 - bodyTop) * 2.4, 0.0, 1.0);
    col *= 1.0 - 0.10 * depth;

    float glint = wave(p * 1.2 + vec2(u_Time * 0.35, -u_Time * 0.2), u_Time);
    col += u_Accent.rgb * 0.12 * smoothstep(0.02, 0.12, glint) * (1.0 - depth);

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
