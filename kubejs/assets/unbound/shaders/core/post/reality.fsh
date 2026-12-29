#version 150

// 全局"现实"滤镜 合成（世界画面后处理：调用时机在 GUI 绘制之前，主帧缓冲里只有纯世界，
// 没有任何 HUD/界面像素；随后 GUI 正常叠画，完全绕过本滤镜）：
//   1) 边缘轻微色散（中心保持像素对齐，不糊）
//   2) 双尺度泛光（近光晕 + 宽光晕，暖色晕影）——太阳/灯/爆炸有真实镜头光晕
//   3) ACES 电影色调映射（部分混合，保住 MC 的鲜艳色块）+ 对比/饱和微调
//   4) 冷暗部 / 暖高光分离色调
//   5) 明显但不夸张的暗角 + 每帧胶片颗粒 + 抖动防色带
// 全程不做模糊/锐化，像素边缘保持锐利。
// 参数由维度配置 GradeCfg 传入（Java: RealityFilter）：
//   GradeCfg[0] = (近光晕强度, 宽光晕强度, 饱和度, 对比度)
//   GradeCfg[1] = (ACES 混入, 分离色调倍率, 暗角下限, 颗粒强度)
// 暗维度（下界/末地/其它非太空维度）用更强一点的泛光/饱和/冷暖分离来补足光感。
uniform sampler2D InSampler;
uniform sampler2D BloomSampler;
uniform sampler2D WideSampler;
uniform float GameTime;
uniform vec4 GradeCfg[2];

uniform vec4 SamplerInfo[1];
#define OutSize (SamplerInfo[0].xy)
#define InSize (SamplerInfo[0].zw)

in vec2 texCoord;
out vec4 fragColor;

float luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec3 aces(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

void main() {
    vec4 gc0 = GradeCfg[0];
    vec4 gc1 = GradeCfg[1];
    if (gc0.x <= 0.0) {
        // 安全回退：与主世界默认配置一致
        gc0 = vec4(0.42, 0.46, 1.14, 1.10);
        gc1 = vec4(0.38, 1.00, 0.74, 0.022);
    }

    vec2 uv = texCoord;
    vec2 pc = uv - 0.5;
    vec2 asp = vec2(OutSize.x / OutSize.y, 1.0);
    float rr = dot(pc * asp, pc * asp) / dot(asp * 0.5, asp * 0.5);

    // ---- 1) 边缘轻微色散：只按半径偏移一点点（R/B 反向），画面中心完全对齐不糊
    //      性能：屏幕中部（rr ≤ 0.16，偏移不足半像素）只采样 1 次；仅边缘多采 2 次
    vec3 c = texture(InSampler, uv).rgb;
    if (rr > 0.16) {
        vec2 off = pc * (rr * 0.0036);
        c.r = texture(InSampler, uv + off).r;
        c.b = texture(InSampler, uv - off).b;
    }

    // ---- 2) 双尺度泛光：屏幕混合保留暗部，暗处不会发灰
    // 2026-12-27 GitHub issue #2 修复「洞穴内异常发白」：
    // 原实现对所有画面套同一泛光强度（近 0.42 + 宽 0.46），在暗场景里只要洞口/缝隙露出一小块亮天空，
    // 强泛光就会把周围洞壁整片洗成纯白。现在按整屏亮度自适应压暗场景的泛光：
    //   ① 3x3 粗采样每点亮度封顶 0.20 后求均值（防止一个亮洞口把整屏均值拉高）：
    //      洞穴/夜晚 ≈0.10~0.13、白天室外 ≈0.19~0.20；
    //   ② 暗场景泛光压到 20%，亮场景保持 100%；
    //   ③ 逐像素再按本像素亮度衰减（暗墙只吃 30% 泛光，亮天空/光源吃满），
    //      洞壁不再被洗白，但亮处的镜头光晕/白天太阳晕仍保留。
    vec3 bn = texture(BloomSampler, uv).rgb;
    vec3 bw = texture(WideSampler, uv).rgb;
    float cappedLum = 0.0;
    for (int iy = 0; iy < 3; iy++) {
        for (int ix = 0; ix < 3; ix++) {
            vec2 suv = vec2((float(ix) + 0.5) / 3.0, (float(iy) + 0.5) / 3.0);
            cappedLum += min(luma(texture(InSampler, suv).rgb), 0.20);
        }
    }
    cappedLum /= 9.0;
    float sceneBloom = mix(0.20, 1.0, smoothstep(0.13, 0.19, cappedLum));
    float pixelBloom = mix(0.30, 1.0, smoothstep(0.04, 0.34, luma(c)));
    vec3 bloom = bn * gc0.x + bw * gc0.y;
    bloom *= vec3(1.06, 0.98, 0.90);         // 光晕整体偏暖，轻微光晕染色
    bloom *= sceneBloom * pixelBloom;
    c = 1.0 - (1.0 - c) * (1.0 - clamp(bloom, 0.0, 1.0));

    // ---- 3) ACES 色调映射：部分混合，压住高光、提一点中间调层次，保持 MC 的鲜艳
    vec3 mapped = aces(c * 1.02);
    c = mix(c, mapped, gc1.x);

    float l = luma(c);
    c = mix(vec3(l), c, gc0.z);              // 饱和度
    c = (c - 0.5) * gc0.w + 0.5;             // 对比
    c = max(c, vec3(0.0));

    // ---- 4) 分离色调：暗部偏冷蓝，高光偏暖
    float sm = gc1.y;
    c += vec3(-0.016, 0.000, 0.024) * sm * (1.0 - smoothstep(0.0, 0.48, l));
    c += vec3( 0.022, 0.010, -0.016) * sm * smoothstep(0.52, 1.0, l);

    // ---- 5) 暗角（四角压到 vigFloor，明显但不挡视线）
    float vig = smoothstep(1.12, 0.30, rr);
    c *= mix(gc1.z, 1.0, vig);

    // ---- 颗粒 + 抖动防色带（每帧变化，保持像素锐度）
    float frame = floor(GameTime * 20000.0);
    float g = hash12(floor(uv * OutSize) + frame * 13.0) - 0.5;
    float gl = luma(c);
    c += g * mix(gc1.w, gc1.w * 0.45454545, smoothstep(0.15, 0.85, gl));
    c += (hash12(uv * OutSize + 7.0) - 0.5) / 255.0;

    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
