#version 150

// ─────────────────────────────────────────────────────────────────────────────
// 高空日/月光晕与大气辉光带（像素风三渲二，2026-12-21 重写）：
//   · 方向按逻辑像素块采样 → 光晕是像素阶梯圆环；
//   · 光晕不做平滑 pow 衰减：离散 4 档硬边色环 + 1 档 Bayer 抖动补缝（像素画发光语言）。
// ─────────────────────────────────────────────────────────────────────────────
uniform mat4 InvProj;
uniform vec3 CameraRight;
uniform vec3 CameraUp;
uniform vec3 CameraForward;
uniform vec3 SunDir;
uniform vec3 MoonDir;
uniform float Factor;      // 高空进度 0~1（世界 Y 驱动）
uniform float MoonVisible; // 月球在地平线上方程度 0~1
uniform float Rain;
uniform float PixelSize;   // 逻辑像素块大小（物理像素）
uniform vec2 ScreenSize;

out vec4 fragColor;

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

void main() {
    // 逻辑像素块采样（与 nh_earth 同一 PixelSize 网格 → 两套高空着色器像素对齐）
    vec2 block = floor(gl_FragCoord.xy / PixelSize);
    vec2 qfc = (block + 0.5) * PixelSize;
    vec2 uv = qfc / ScreenSize;
    vec2 ndc = uv * 2.0 - 1.0;
    vec4 vp = InvProj * vec4(ndc, 1.0, 1.0);
    vec3 vdir = normalize(vp.xyz / vp.w);
    vec3 D = normalize(CameraRight * vdir.x + CameraUp * vdir.y - CameraForward * vdir.z);

    float f = clamp(Factor, 0.0, 1.0);
    float clear = 1.0 - clamp(Rain, 0.0, 1.0) * 0.85;
    float dith = bayer4(block);
    vec3 col = vec3(0.0);

    // ── 太阳：4 档硬边像素光环（核心白 → 金 → 橙 → 暖红薄晕）──
    float sd = dot(D, SunDir);
    float sunCore = step(0.99955, sd);
    float sunRing1 = step(0.99850, sd);
    float sunRing2 = step(0.9930, sd);
    float sunRing3 = step(0.955 + dith * 0.012, sd);
    float sunWide = step(0.840 + dith * 0.02, sd);
    vec3 sunCol = vec3(1.0, 0.97, 0.86) * sunCore * 1.30
                + vec3(1.0, 0.84, 0.46) * sunRing1 * 0.42
                + vec3(1.0, 0.66, 0.30) * sunRing2 * 0.20
                + vec3(1.0, 0.48, 0.20) * sunRing3 * 0.10
                + vec3(0.92, 0.36, 0.14) * sunWide * 0.045;
    col += sunCol * f * (0.35 + 0.65 * f) * clear;

    // ── 月球：冷白 3 档像素光环 ──
    float md = dot(D, MoonDir);
    float moonCore = step(0.99960, md);
    float moonRing1 = step(0.9980, md);
    float moonRing2 = step(0.980 + dith * 0.012, md);
    float moonWide = step(0.900 + dith * 0.02, md);
    vec3 moonCol = vec3(0.90, 0.95, 1.0) * moonCore * 0.75
                 + vec3(0.76, 0.86, 1.0) * moonRing1 * 0.30
                 + vec3(0.56, 0.70, 0.96) * moonRing2 * 0.14
                 + vec3(0.40, 0.54, 0.86) * moonWide * 0.05;
    col += moonCol * f * MoonVisible * clear;

    // ── 过渡高度地平线大气辉光带：离散 2 档像素带 ──
    float airNear = step(abs(D.y + 0.015), 0.030 + dith * 0.004);
    float airFar = step(abs(D.y + 0.015), 0.085 + dith * 0.008);
    col += vec3(0.10, 0.24, 0.56) * airNear * f * (1.0 - f) * 1.35
         + vec3(0.055, 0.13, 0.30) * airFar * (1.0 - airNear) * f * (1.0 - f) * 0.75;

    // 加法混合输出（色阶量化到 6 档，保持像素调色板一致的硬边感）
    col = floor(col * 6.0 + 0.5) / 6.0;
    fragColor = vec4(col, 1.0);
}
