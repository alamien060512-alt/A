#version 330
#extension GL_ARB_separate_shader_objects : require

// Copy of minecraft:core/screenquad with the UV scaled into the active (scaled) corner of the
// render target. The scale is (1, 1) whenever dynamic resolution is not active for the bound input.
layout(push_constant) uniform AdaptiveResPush {
    vec2 UvScale;
} adaptiveres;

layout(location = 0) out vec2 texCoord;

void main() {
    vec2 uv = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
    vec4 pos = vec4(uv * vec2(2, 2) + vec2(-1, -1), 0, 1);

    gl_Position = pos;
    texCoord = uv * adaptiveres.UvScale;
}
