#version 150

in vec3 Position;
in vec2 UV0;

out vec2 texCoord0;

void main() {
    // 全屏四边形：顶点已是 NDC 坐标，不走矩阵；UV 与 NDC 一一对应（xy*2-1）
    gl_Position = vec4(Position.xy, 0.0, 1.0);
    texCoord0 = UV0;
}
