#version 150

// 全局"现实"滤镜 第 1 步：高光提取（输入 = 主画面，输出 = 半分辨率泛光源）
// 阈值/基数/增益由维度配置 BrightCfg 传入（Java: RealityFilter）：
//   BrightCfg[0] = (软阈值下限, 软阈值上限, 扣减基数, 1/范围)
//   BrightCfg[1] = (泛光增益, 0, 0, 0)
// 主世界/月球用标准阈值；下界/末地/其它非太空维度用更低的阈值，让岩浆/灯/水晶
// 这些暗场景里的光源同样能溢出光晕（uniform 缺失时回退到主世界默认值）。
uniform sampler2D InSampler;
uniform vec4 BrightCfg[2];

uniform vec4 SamplerInfo[1];
#define OutSize (SamplerInfo[0].xy)
#define InSize (SamplerInfo[0].zw)

in vec2 texCoord;
out vec4 fragColor;

void main() {
    vec4 bc = BrightCfg[0];
    vec4 bg = BrightCfg[1];
    if (bc.x <= 0.0) {
        // 安全回退：与主世界默认配置一致
        bc = vec4(0.72, 0.98, 0.66, 2.9411765);
        bg = vec4(1.0, 0.0, 0.0, 0.0);
    }

    vec3 c = texture(InSampler, texCoord).rgb;
    float l = max(max(c.r, c.g), c.b);
    float k = smoothstep(bc.x, bc.y, l);
    // 扣掉基础亮度，只把高光“溢出”的部分送进泛光缓冲
    vec3 hi = max(c - vec3(bc.z), vec3(0.0)) * bc.w;
    fragColor = vec4(clamp(hi * k * bg.x, 0.0, 1.0), 1.0);
}
