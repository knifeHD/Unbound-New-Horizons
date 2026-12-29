#version 150

// ─────────────────────────────────────────────────────────────────────────────
// 全屏溶解过渡（像素风三渲二，2026-12-21 统一风格重写：与 nh_earth / nh_sky_glow / HUD 同一像素语言）
//   · 全部按逻辑像素块（PixelSize 物理像素）量化采样 → 溶解边缘是阶梯像素块，不是平滑烟雾；
//   · 噪声自身 2 档量化 + 4×4 Bayer 抖动，溶解边界硬切；
//   · 边缘辉光为 2 档硬边色带（亮青芯 + 深蓝外带），颜色末 4 档量化。
// ─────────────────────────────────────────────────────────────────────────────
uniform vec4 ColorModulator;
uniform float Progress;
uniform float Time;
uniform vec2 ScreenSize;   // 帧缓冲物理尺寸
uniform float PixelSize;   // 逻辑像素块大小（物理像素）

in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float bayer4(vec2 cell) {
    int x = int(mod(cell.x, 4.0));
    int y = int(mod(cell.y, 4.0));
    int i = y * 4 + x;
    float m = 0.0;
    if (i == 0) m = 0.0; else if (i == 1) m = 8.0; else if (i == 2) m = 2.0; else if (i == 3) m = 10.0;
    else if (i == 4) m = 12.0; else if (i == 5) m = 4.0; else if (i == 6) m = 14.0; else if (i == 7) m = 6.0;
    else if (i == 8) m = 3.0; else if (i == 9) m = 11.0; else if (i == 10) m = 1.0; else if (i == 11) m = 9.0;
    else if (i == 12) m = 15.0; else if (i == 13) m = 7.0; else if (i == 14) m = 13.0; else m = 5.0;
    return m / 16.0 - 0.5;
}

float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = floor(f * 2.0 + 0.5) / 2.0; // 2 档量化 → 块状噪声
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm(vec2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * vnoise(p);
        p = p * 2.03 + vec2(17.3, 9.1);
        a *= 0.5;
    }
    return v;
}

void main() {
    // 逻辑像素块采样（gl_FragCoord 为物理帧缓冲像素）
    vec2 block = floor(gl_FragCoord.xy / PixelSize);
    vec2 qfc = (block + 0.5) * PixelSize;
    vec2 uv = qfc / ScreenSize;
    float aspect = ScreenSize.x / max(ScreenSize.y, 1.0);
    vec2 p = vec2(uv.x * aspect, uv.y);

    float dith = bayer4(block);
    float n = fbm(p * 4.5 + vec2(3.1, 7.7));
    n = clamp((n - 0.18) / 0.60, 0.0, 1.0);
    n = floor(n * 6.0 + 0.5) / 6.0; // 噪声高度 6 档像素阶梯

    float c = clamp(Progress, 0.0, 1.0);
    float t = c * 1.5 - 0.25;
    // 硬切溶解边（Bayer 抖动补缝）：t 吃掉噪声低的区域，到 1.0 时全黑
    float alpha = step(n + dith * 0.05, t);
    // 边缘辉光：2 档硬边色带（内侧亮青芯、外侧深蓝薄带）
    float dEdge = t - n;
    float rimCore = alpha * step(dEdge, 0.045 + dith * 0.015);
    float rimOuter = alpha * step(dEdge, 0.105 + dith * 0.03);

    // 像素闪烁：整块亮暗 2 档（不做平滑 sin 渐变）
    float flick = step(0.5, fract(Time * 3.0 + floor(n * 12.0) * 0.37));
    vec3 col = vec3(0.012, 0.016, 0.028);
    col = mix(col, vec3(0.16, 0.32, 0.62), rimOuter);
    col = mix(col, vec3(0.46, 0.80, 1.0), rimCore * mix(0.72, 1.0, flick));
    // 末 4 档色阶量化
    col = floor(col * 4.0 + 0.5) / 4.0;

    fragColor = vec4(col, alpha * vertexColor.a) * ColorModulator;
}
