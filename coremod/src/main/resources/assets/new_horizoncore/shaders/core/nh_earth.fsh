#version 150

// ─────────────────────────────────────────────────────────────────────────────
// 高空动态地球（像素风三渲二着色器，2026-12-21 23:0x 重写：与 HUD/星图/爆炸特效同一像素语言）
//   · 所有采样按逻辑像素块量化（PixelSize 物理像素/块）→ 地形/云/海面天然出马赛克像素块；
//   · 明暗全部做「有限色阶 + Bayer 有序抖动」过渡（无平滑渐变、无软高光、无 tonemap）；
//   · 星球外缘压深色描边，大气临边辉光做 3 档硬边色带；夜面城市灯为硬边亮点块。
// ─────────────────────────────────────────────────────────────────────────────
uniform mat4 InvProj;
uniform vec3 CameraRight;
uniform vec3 CameraUp;
uniform vec3 CameraForward;
uniform vec3 CameraPos;
uniform vec3 PlanetCenter;
uniform vec3 SunDir;
uniform float Factor;      // 地球显隐 0~1（世界 Y：云层上 16→170 格）
uniform float SpaceFactor; // 大气稀薄 0~1（世界 Y：云层上 30→185 格）
uniform float Time;        // 秒
uniform float AltitudeM;   // 真实高度（米，仅调试保留）
uniform float PixelSize;   // 逻辑像素块大小（物理像素）
uniform vec2 ScreenSize;   // 帧缓冲尺寸（物理像素）
uniform sampler2D EarthMap;

out vec4 fragColor;

const float PI = 3.14159265359;
const float PLANET_R = 420.0;          // 视觉星球半径（格）
const float MAP_ANG = 1.6666667;       // 贴图圆盘覆盖的球面极角（= 700 / 420 弧度）

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float bayer4(vec2 cell) {
    // 4×4 Bayer 有序抖动矩阵（按逻辑像素块取模，抖动纹样对齐像素网格）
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
    f = floor(f * 2.0 + 0.5) / 2.0; // 噪声自身也做 2 档量化 → 块状云/岩面
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm(vec2 p) {
    float v = 0.0;
    float a = 0.5;
    mat2 rot = mat2(0.80, 0.60, -0.60, 0.80);
    for (int i = 0; i < 4; i++) {
        v += a * vnoise(p);
        p = rot * p * 2.03 + vec2(11.7, 5.3);
        a *= 0.5;
    }
    return v;
}

// 有限色阶量化 + Bayer 抖动（pixel-art 明暗过渡）
float qband(float v, float levels, float dither) {
    return clamp(floor(clamp(v, 0.0, 1.0) * levels + 0.5 + dither) / levels, 0.0, 1.0);
}

vec3 qcolor(vec3 c, float levels) {
    return clamp(floor(c * levels + 0.5) / levels, 0.0, 1.0);
}

void main() {
    // 逻辑像素块：把片元坐标吸到 PixelSize 网格中心再反投影（逐块一致 → 整幅画面像素风）
    vec2 block = floor(gl_FragCoord.xy / PixelSize);
    vec2 qfc = (block + 0.5) * PixelSize;
    vec2 uv = qfc / ScreenSize;
    vec2 ndc = uv * 2.0 - 1.0;
    vec4 vp = InvProj * vec4(ndc, 1.0, 1.0);
    vec3 vdir = normalize(vp.xyz / vp.w);
    vec3 D = normalize(CameraRight * vdir.x + CameraUp * vdir.y - CameraForward * vdir.z);

    // 射线-视觉星球求交
    vec3 oc = CameraPos - PlanetCenter;
    float b = dot(oc, D);
    float c = dot(oc, oc) - PLANET_R * PLANET_R;
    float disc = b * b - c;
    if (disc < 0.0) {
        discard;
    }
    float tNear = -b - sqrt(disc);
    if (tNear < 0.0) {
        discard;
    }
    vec3 H = CameraPos + D * tNear;
    vec3 N = normalize(H - PlanetCenter);

    // 极方位等距投影 → 地图圆盘（种子真实地形贴图）
    float theta = acos(clamp(N.y, -1.0, 1.0));
    vec2 dir2 = normalize(vec2(N.x, N.z) + vec2(1e-6));
    float rmap = theta / MAP_ANG * 0.5;
    vec2 muv = vec2(0.5) + dir2 * rmap;
    vec4 mp = texture(EarthMap, clamp(muv, vec2(0.001), vec2(0.999)));
    float inMap = step(rmap, 0.5);
    float landMask = step(0.5, mp.a) * inMap;

    float dither = bayer4(block);
    float dither2 = bayer4(block + vec2(2.0, 1.0));

    // 昼夜：4 档明暗 + 抖动过渡（无平滑）
    float ndl = dot(N, SunDir);
    float dayRaw = smoothstep(-0.12, 0.30, ndl);
    float day = qband(dayRaw, 4.0, dither * 0.55);
    float twilight = step(0.02, dayRaw) * step(dayRaw, 0.42);

    // 水面：深浅海水 → 5 档色阶 + 流动像素波纹
    vec3 deepOcean = vec3(0.030, 0.075, 0.200);
    vec3 waterCol = mix(deepOcean, qcolor(mp.rgb, 5.0), inMap);
    vec2 polar = dir2 * (theta * 4.0);
    float wq1 = fbm(polar * 5.0 + vec2(Time * 0.045, -Time * 0.032));
    float wq2 = fbm(polar * 11.0 - vec2(Time * 0.075, Time * 0.041));
    float wave = qband(wq1 * 0.65 + wq2 * 0.35, 5.0, dither * 0.4);
    vec3 oceanFinal = waterCol * (0.62 + 0.78 * wave) * mix(0.62, 1.0, inMap);
    // 硬边太阳镜面反光（像素格闪烁，不做平滑 pow 高光）
    vec2 glCell = floor(muv * 150.0 + vec2(Time * 2.4, -Time * 1.7));
    float glint = step(0.972, hash21(glCell)) * step(0.52, wq1) * step(0.30, dayRaw);
    oceanFinal += vec3(1.0, 0.95, 0.80) * glint * 0.95;

    // 陆地：地图基础色 6 档量化 + 像素地形起伏（4 档）+ 山脊暗线
    vec3 landBase = qcolor(mp.rgb, 6.0);
    float micro = fbm(muv * 42.0 + vec2(7.1, 3.3));
    float ridge = 1.0 - abs(fbm(muv * 17.0 + vec2(2.3, 8.9)) * 2.0 - 1.0);
    float microQ = qband(micro, 4.0, dither2 * 0.45);
    float ridgeStep = step(0.80, ridge);
    float speck = step(0.80, hash21(floor(muv * 170.0))) * 0.08;
    vec3 landFinal = landBase * (0.72 + 0.36 * microQ - 0.16 * ridgeStep + speck);
    // 陆缘深色描边（贴图 alpha 边缘 → 地图外 1 像素暗线感）
    float edgeShade = step(0.50, mp.a) * (1.0 - smoothstep(0.40, 0.50, mp.a));

    vec3 surf = mix(oceanFinal, landFinal, landMask);

    // 云层：像素块 fbm → 2 档硬边（外缘抖动、核心实心）+ 像素云影
    float ctime = Time * 0.014;
    mat2 crot = mat2(cos(ctime), -sin(ctime), sin(ctime), cos(ctime));
    vec2 cq = (muv - 0.5);
    vec2 cp = crot * cq * 7.5;
    vec2 warp = vec2(fbm(cp * 1.15 + vec2(1.7, 9.2)), fbm(cp * 1.15 + vec2(8.3, 2.8))) - 0.5;
    vec2 cdrift = cp + warp * 1.2 + vec2(ctime * 0.9, ctime * 0.25);
    float cl = fbm(cdrift * 2.4);
    float cloudEdge = step(0.535 + dither * 0.06, cl);
    float cloudCore = step(0.615, cl);
    float cloud = cloudEdge * mix(0.70, 1.0, cloudCore);
    cloud *= mix(0.55, 1.0, step(rmap, 0.44)); // 近地平线云带略稀
    // 云影：向背光方向偏移半格投下像素阴影
    float clSh = fbm((cdrift + vec2(0.05, 0.04)) * 2.4);
    float cloudShadow = step(0.56, clSh) * landMask * (1.0 - cloudEdge);
    surf *= 1.0 - 0.34 * cloudShadow;
    // 云色按昼夜 3 档（白天白 / 晨昏暖橙 / 夜面冷灰蓝）
    vec3 cloudDay = vec3(0.96, 0.96, 0.94);
    vec3 cloudDusk = vec3(0.96, 0.52, 0.28);
    vec3 cloudNight = vec3(0.12, 0.15, 0.22);
    vec3 cloudCol = mix(cloudNight, cloudDay, step(0.25, dayRaw));
    cloudCol = mix(cloudCol, cloudDusk, twilight * 0.85);
    surf = mix(surf, cloudCol, cloud * 0.94);

    // 昼夜光照：4 档硬切 + 抖动；晨昏线暖色块
    vec3 lit = vec3(0.05 + 0.95 * day);
    vec3 col = surf * lit;
    col += surf * vec3(0.95, 0.44, 0.18) * twilight * 0.45;

    // 夜面城市灯光：硬边单像素亮点（只亮在陆地、晴空、夜面）
    vec2 cityCell = floor(muv * 210.0);
    float cityRegion = step(0.58, fbm(muv * 21.0 + vec2(5.0, 7.0)));
    float cityDot = step(0.80, hash21(cityCell + vec2(13.0, 29.0)));
    float cityOn = cityRegion * cityDot * landMask * step(dayRaw, 0.22) * step(cloudEdge, 0.5);
    col += vec3(1.0, 0.72, 0.30) * cityOn * 1.4;

    // 大气临边：3 档硬边色带（随大气稀薄系数减弱）
    vec3 V = -D;
    float fres = pow(1.0 - clamp(dot(N, V), 0.0, 1.0), 3.0);
    float atmo = 1.0 - SpaceFactor * 0.70;
    float rimBand = step(0.30, fres) * 0.45 + step(0.58, fres) * 0.55;
    col += vec3(0.16, 0.42, 0.98) * rimBand * step(0.25, dayRaw) * 0.42 * atmo;
    // 星球外轮廓深色描边（像素画描边语言）
    float outline = step(0.80, fres);
    col = mix(col, vec3(0.035, 0.055, 0.11), outline * 0.55);

    // 最终：每通道 7 档色阶 + Bayer 抖动（全画面统一像素调色板）
    col = qband(col.r, 7.0, dither * 0.55) * vec3(1.0, 0.0, 0.0)
        + qband(col.g, 7.0, dither * 0.55) * vec3(0.0, 1.0, 0.0)
        + qband(col.b, 7.0, dither * 0.55) * vec3(0.0, 0.0, 1.0);

    float alpha = clamp(floor(clamp(Factor, 0.0, 1.0) * 6.0 + 0.5) / 6.0, 0.0, 1.0);
    fragColor = vec4(col, alpha);
}
