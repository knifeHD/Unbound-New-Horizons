#version 150

// 全局"现实"滤镜 泛光模糊（水平方向）：5-tap 线性采样高斯
uniform sampler2D InSampler;

uniform vec4 SamplerInfo[1];
#define OutSize (SamplerInfo[0].xy)
#define InSize (SamplerInfo[0].zw)

in vec2 texCoord;
out vec4 fragColor;

void main() {
    vec2 px = 1.0 / InSize;
    vec2 dir = vec2(1.0, 0.0) * px * 1.1;
    vec3 sum = texture(InSampler, texCoord).rgb * 0.2270270270;
    sum += (texture(InSampler, texCoord + dir * 1.3846153846).rgb + texture(InSampler, texCoord - dir * 1.3846153846).rgb) * 0.3162162162;
    sum += (texture(InSampler, texCoord + dir * 3.2307692308).rgb + texture(InSampler, texCoord - dir * 3.2307692308).rgb) * 0.0702702703;
    fragColor = vec4(sum, 1.0);
}
