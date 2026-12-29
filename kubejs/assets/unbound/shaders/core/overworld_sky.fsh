#version 150

// 主世界 3D 天空盒（全屏远场着色）：像素 MC 美术 + 渲染器级真实环境感
//   Sampler0 = 128x64 月球等距柱状像素贴图（NEAREST 采样）
//   真实天象比例：太阳视半径 0.265°、月球视半径 0.259°（约 1:1，真实 400:1 距离与直径之比）
//   月球：真实 3D 球体射线求交、潮汐锁定月面、日照相位由日月几何自动得出（新月/弦/满月/残月）
//   大气：瑞利蓝天天穹、日落暖橙带、太阳米氏光晕与低空红化、夜间深空星野、雨雾降对比
//   日食：月球实体挡住太阳 → 全食时月球轮廓外出现日冕/色球环，白昼骤暗
//   月食：月面血色化（BloodMoon）
uniform sampler2D Sampler0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 ColorModulator;
uniform float SunX;
uniform float SunY;
uniform float SunZ;
uniform float MoonX;
uniform float MoonY;
uniform float MoonZ;
uniform float MoonR;          // 月球视半径（弧度，日食全食时略微放大）
uniform float SkyTime;
uniform float MoonLibration;  // 经度天平动（弧度）
uniform float BloodMoon;      // 月食强度 0..1
uniform float RainAmount;     // 0..1
uniform float NhSpace;        // 2026-12-21 NH：高空空气稀薄度 0~1（主世界世界 Y：云上 30→185 格）——1=深空无大气

in vec2 vNdc;
in vec2 vUv;
in vec4 vColor;
out vec4 fragColor;

const float PI = 3.14159265358979;
const float SUN_R = 0.00465;   // 太阳视半径（弧度）≈ 0.266°

float hash13(vec3 p3) {
    p3 = fract(p3 * 0.1031);
    p3 += dot(p3, p3.zyx + 31.32);
    return fract((p3.x + p3.y) * p3.z);
}

vec3 hash33(vec3 p3) {
    p3 = fract(p3 * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yxz + 33.33);
    return fract((p3.xxy + p3.yxx) * p3.zyx);
}

float vnoise(vec3 p) {
    vec3 i = floor(p);
    vec3 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = mix(hash13(i), hash13(i + vec3(1.0, 0.0, 0.0)), f.x);
    float b = mix(hash13(i + vec3(0.0, 1.0, 0.0)), hash13(i + vec3(1.0, 1.0, 0.0)), f.x);
    float c = mix(hash13(i + vec3(0.0, 0.0, 1.0)), hash13(i + vec3(1.0, 0.0, 1.0)), f.x);
    float d = mix(hash13(i + vec3(0.0, 1.0, 1.0)), hash13(i + vec3(1.0, 1.0, 1.0)), f.x);
    return mix(mix(a, b, f.y), mix(c, d, f.y), f.z);
}

// 程序化方形像素星点（三层视差、闪烁、色温）
vec3 stars(vec3 d, float t) {
    vec3 col = vec3(0.0);
    for (int layer = 0; layer < 3; layer++) {
        float fl = float(layer);
        float scale = 120.0 + fl * 82.0;
        vec3 p = d * scale;
        vec3 cell = floor(p);
        vec3 f = fract(p);
        vec3 rnd = hash33(cell + fl * 19.19);
        vec3 sp = vec3(0.28) + 0.44 * rnd;
        float dist = max(abs(f.x - sp.x), max(abs(f.y - sp.y), abs(f.z - sp.z)));
        float size = 0.15 - fl * 0.02;
        float core = 1.0 - smoothstep(size * 0.45, size, dist);
        float pick = hash13(cell * 1.37 + fl * 7.71);
        float threshold = 0.84 + fl * 0.03;
        float star = step(threshold, pick) * core;
        float tw = 0.74 + 0.26 * sin(t * (1.1 + rnd.x * 2.4) + rnd.y * 43.0);
        vec3 tint = mix(vec3(0.70, 0.82, 1.0), vec3(1.0, 0.86, 0.68), rnd.z * rnd.z);
        float bright = (0.55 + fl * 0.25) * (0.35 + 0.65 * rnd.z);
        col += tint * (star * tw * bright);
    }
    return col;
}

void main() {
    // 裁剪空间 → 视空间 → 世界（天球）方向
    vec3 viewDir = normalize(vec3(vNdc.x / ProjMat[0][0], vNdc.y / ProjMat[1][1], -1.0));
    vec3 dir = normalize(transpose(mat3(ModelViewMat)) * viewDir);

    vec3 sunDir = normalize(vec3(SunX, SunY, SunZ));
    vec3 moonDir = normalize(vec3(MoonX, MoonY, MoonZ));
    float sunUp = sunDir.y;
    float sunAng = acos(clamp(dot(dir, sunDir), -1.0, 1.0));
    float mu = max(dot(dir, sunDir), 0.0);
    float h = clamp(dir.y, 0.0, 1.0);
    float rain = clamp(RainAmount, 0.0, 1.0);

    // 日月夹角 → 日食覆盖率（1=全食 0=无遮挡）
    float sep = acos(clamp(dot(sunDir, moonDir), -1.0, 1.0));
    float cover = 1.0 - smoothstep(SUN_R - MoonR * 0.15, SUN_R + MoonR * 1.04, sep);
    float sunAbove = smoothstep(-0.04, 0.06, sunUp);
    float eclDim = cover * sunAbove;

    // 昼夜权重
    float dayF = smoothstep(-0.14, 0.14, sunUp);
    float duskF = smoothstep(-0.30, -0.03, sunUp) * (1.0 - smoothstep(0.16, 0.42, sunUp));
    float nightF = 1.0 - smoothstep(-0.22, -0.02, sunUp);

    // ---------- 夜间深空：极深底色 + 淡银河带 + 星野 ----------
    vec3 night = vec3(0.0035, 0.0062, 0.015);
    vec3 bandN = normalize(vec3(0.42, 0.36, -0.83));
    float bandCoord = dot(dir, bandN) * 2.5;
    float band = exp(-bandCoord * bandCoord);
    float neb = vnoise(dir * 5.5) * 0.60 + vnoise(dir * 13.0) * 0.40;
    night += vec3(0.020, 0.026, 0.050) * band * smoothstep(0.32, 0.86, neb);
    night += vec3(0.009, 0.005, 0.014) * smoothstep(0.55, 0.96, vnoise(dir * 3.1 + vec3(11.0)));
    float starVis = nightF * (1.0 - rain);
    night += stars(dir, SkyTime) * starVis * 1.15;

    // ---------- 白昼天穹：瑞利散射渐变（太阳低时地平偏暖橙），避免过曝 ----------
    float lowSun = 1.0 - smoothstep(-0.06, 0.38, sunUp);
    vec3 zen = mix(vec3(0.085, 0.225, 0.620), vec3(0.10, 0.14, 0.42), lowSun * 0.55);
    vec3 hor = mix(vec3(0.47, 0.67, 0.92), vec3(0.86, 0.40, 0.20), lowSun * 0.80);
    vec3 dayCol = mix(hor, zen, pow(h, 0.50));
    dayCol *= mix(0.62, 1.0, smoothstep(-0.10, 0.05, dir.y));
    float clearSky = 1.0 - rain * 0.55;
    // 太阳周围米氏光晕（低空转暖色，强度受控）
    vec3 mieTint = mix(vec3(1.0, 0.93, 0.82), vec3(1.0, 0.50, 0.22), lowSun);
    dayCol += mieTint * (exp(-sunAng * 24.0) * 0.16 + pow(mu, 42.0) * 0.10) * dayF * clearSky;
    dayCol += vec3(0.70, 0.80, 1.0) * pow(mu, 6.0) * 0.08 * dayF;

    // ---------- 暮光：近地平暖橙带（靠太阳方位更亮）+ 对侧淡紫红 ----------
    vec2 dh = dir.xz / max(length(dir.xz), 1.0e-4);
    vec2 sh = sunDir.xz / max(length(sunDir.xz), 1.0e-4);
    float side = pow(max(dot(dh, sh), 0.0), 3.0);
    float horizonBand = exp(-h * 7.5) * smoothstep(-0.12, 0.03, dir.y);
    vec3 duskWarm = mix(vec3(1.0, 0.34, 0.10), vec3(1.0, 0.58, 0.25), smoothstep(-0.10, 0.20, sunUp));
    vec3 duskCol = duskWarm * horizonBand * (0.05 + 0.32 * side) * duskF;
    duskCol += vec3(0.42, 0.13, 0.26) * horizonBand * 0.10 * duskF;

    // ---------- 合成底色 ----------
    vec3 col = mix(night, dayCol, dayF);
    col += duskCol * mix(0.35, 1.0, dayF);
    // 日食压暗白昼（全食时骤暗）
    col *= 1.0 - 0.80 * smoothstep(0.35, 0.98, eclDim) * dayF;

    // ---------- NH 高空：大气天穹/暮光随空气稀薄被太空底色取代（蓝 → 近黑；昼夜都生效）----------
    float nhS = clamp(NhSpace, 0.0, 1.0);
    vec3 nhSpaceCol = vec3(0.0035, 0.0055, 0.014);
    col = mix(col, nhSpaceCol, nhS);
    // 星野：高空（白天也一样）按稀薄度显现并保持亮度，不被上一步的混色压掉
    col += stars(dir, SkyTime) * nhS * (1.0 - rain) * 1.20;

    // ---------- 太阳 ----------
    float sunLow = 1.0 - smoothstep(0.02, 0.36, sunUp);
    vec3 sunTint = mix(vec3(1.0, 0.985, 0.94), vec3(1.0, 0.46, 0.19), sunLow);
    float aaSun = max(fwidth(sunAng), 1.0e-5) * 0.75;
    float sunDisc = 1.0 - smoothstep(SUN_R - aaSun, SUN_R + aaSun, sunAng);
    float limb = clamp(sunAng / SUN_R, 0.0, 1.0);
    float limbDark = 0.60 + 0.40 * sqrt(max(0.0, 1.0 - limb * limb * 0.80));
    vec3 sunCol = sunTint * (0.92 * limbDark + 0.16 * limb);
    float sunVis = smoothstep(-0.05, 0.012, sunUp);
    col = mix(col, sunCol * 1.06, sunDisc * sunVis * mix(1.0, 0.22, rain));
    // 太阳光晕（日食时减弱）
    vec3 glowTint = mix(vec3(1.0, 0.90, 0.76), vec3(1.0, 0.46, 0.20), sunLow);
    float sunGlow = exp(-sunAng * 110.0) * 0.42 + exp(-sunAng * 30.0) * 0.10;
    // NH：太阳米氏光晕属大气散射，高空按稀薄度淡出（太空里只留干净日轮 + NH 自绘光晕）
    col += glowTint * sunGlow * sunVis * (1.0 - rain * 0.7) * (0.50 + 0.50 * (1.0 - cover)) * (1.0 - nhS * 0.92);

    // ---------- 月球：真实 3D 球体射线求交 + 解析轮廓抗锯齿（永远是圆球，不是方形贴片） ----------
    float cosM = clamp(dot(dir, moonDir), -1.0, 1.0);
    float moonAng = acos(cosM);
    float sinR = sin(MoonR);
    float sinE2 = max(0.0, 1.0 - cosM * cosM);
    float discr = sinR * sinR - sinE2;
    float aaMoon = max(fwidth(moonAng), 1.0e-5) * 0.75;
    bool moonEdge = moonAng < MoonR + aaMoon * 2.0;

    if (moonEdge) {
        bool hit = discr > 0.0 && cosM > 0.0;
        // 命中点 / 轮廓外侧用最近点（临边法线）近似，边缘覆盖由解析覆盖率控制
        float tHit = hit ? cosM - sqrt(max(discr, 0.0)) : cosM;
        vec3 N = normalize(dir * tHit - moonDir + vec3(0.0, 1.0e-7, 0.0));

        // 潮汐锁定：月面局部坐标随 moonDir 转动（近地面永远朝地球），叠加天平动
        vec3 up = vec3(0.0, 1.0, 0.0);
        vec3 right = normalize(cross(up, moonDir) + vec3(1.0e-5, 0.0, 0.0));
        vec3 up2 = normalize(cross(moonDir, right));
        float lx = dot(N, right);
        float ly = dot(N, up2);
        float lz = dot(N, -moonDir);
        float cl = cos(MoonLibration);
        float sl = sin(MoonLibration);
        float rx = lx * cl + lz * sl;
        float rz = -lx * sl + lz * cl;
        float lat = asin(clamp(ly, -1.0, 1.0));
        float lon = atan(rx, rz);
        vec2 uv = vec2(lon / (2.0 * PI) + 0.5, 0.5 - lat / PI);

        vec3 albedo = texture(Sampler0, uv).rgb;
        float ndl = dot(N, sunDir);
        float limb = clamp(dot(N, -dir), 0.0, 1.0);   // 球面观感：临边法线衰减（Lambert 已自动包含）
        float lit = clamp(ndl, 0.0, 1.0);
        float term = smoothstep(-0.04, 0.10, ndl) * (1.0 - smoothstep(0.08, 0.32, ndl));
        vec3 sunL = mix(vec3(1.0, 0.97, 0.92), vec3(1.0, 0.68, 0.42), term * 0.55);
        vec3 moonLit = albedo * sunL * lit * 1.16;
        // 地球反照（暗面极弱冷光）
        moonLit += albedo * vec3(0.055, 0.080, 0.130) * 0.50;
        // 极弱临边微亮（球体轮廓感）
        moonLit += albedo * vec3(0.80, 0.86, 1.0) * pow(1.0 - limb, 3.0) * 0.05 * lit;
        // 低空红化（NH：高空无大气 → 月面恢复中性灰白）
        float airHigh = smoothstep(-0.02, 0.30, moonDir.y);
        moonLit *= mix(vec3(1.0, 0.74, 0.58), vec3(1.0), mix(airHigh, 1.0, nhS));
        // 月食血色化
        vec3 blood = moonLit * vec3(1.15, 0.40, 0.24) * 0.82 + albedo * vec3(0.20, 0.06, 0.03) * 0.55 * lit;
        vec3 moonCol = mix(moonLit, blood, BloodMoon);
        // 白昼时被亮蓝天空冲淡（日食时月面保持暗色；NH：太空无大气散射 → 不再被天光洗白）
        float wash = dayF * 0.30 * (1.0 - smoothstep(0.0, 0.30, cover)) * (1.0 - BloodMoon * 0.85) * (1.0 - nhS);
        moonCol = mix(moonCol, col * 1.12 + vec3(0.24, 0.31, 0.42), wash);

        // 球形轮廓覆盖率（解析抗锯齿：圆，不是方）
        float cov = smoothstep(MoonR + aaMoon, MoonR - aaMoon, moonAng);
        // 大气消光 / 地平线遮挡（日食时保持不透明以遮住太阳；NH：太空无大气消光）
        float moonVis = mix(mix(0.60, 1.0, smoothstep(-0.02, 0.22, moonDir.y)), 1.0, nhS);
        moonVis = max(moonVis, smoothstep(0.02, 0.20, cover));
        moonVis *= (1.0 - rain * 0.30);
        moonVis *= smoothstep(-0.012, 0.016, moonDir.y);
        col = mix(col, moonCol, cov * moonVis);

        // 月球边缘微光晕（满月亮）
        float moonGlow = exp(-(moonAng - MoonR) * 70.0);
        float phaseLit = clamp((1.0 - dot(sunDir, moonDir)) * 0.5, 0.0, 1.0);
        col += vec3(0.62, 0.70, 0.88) * moonGlow * 0.06 * phaseLit * nightF * (1.0 - rain) * cov * (1.0 - nhS * 0.85);
    } else if (moonAng < 0.12) {
        // 月晕（球外）
        float halo = exp(-(moonAng - MoonR) * 55.0);
        float phaseLit = clamp((1.0 - dot(sunDir, moonDir)) * 0.5, 0.0, 1.0);
        float above = smoothstep(-0.01, 0.03, moonDir.y);
        col += vec3(0.62, 0.70, 0.90) * halo * 0.09 * phaseLit * mix(nightF, 0.25, dayF) * above * (1.0 - rain) * (1.0 - nhS * 0.85);
    }

    // ---------- 日全食：日冕流线 + 暖红色球环（仅覆盖度高时出现） ----------
    if (cover > 0.02 && sunAbove * sunVis > 0.01) {
        float r = sunAng / SUN_R;
        float full = smoothstep(0.78, 0.99, cover);
        vec3 sright = normalize(cross(vec3(0.0, 1.0, 0.0), sunDir) + vec3(1.0e-5, 0.0, 0.0));
        vec3 sup = cross(sunDir, sright);
        float phi = atan(dot(dir, sup), dot(dir, sright));
        float rays = 0.55 + 0.45 * (sin(phi * 5.0 + 1.3) * 0.45 + sin(phi * 9.0 - 0.7) * 0.30 + sin(phi * 15.0 + 2.1) * 0.25);
        rays = clamp(rays, 0.18, 1.0);
        float weather = 1.0 - rain * 0.6;
        if (moonAng > MoonR) {
            float glowR = exp(-max(r - 1.0, 0.0) * 1.85);
            float inner = exp(-max(r - 1.0, 0.0) * 8.5);
            col += vec3(0.86, 0.90, 1.0) * glowR * 0.62 * rays * full * sunVis * weather;
            col += vec3(1.0, 0.93, 0.82) * inner * 0.55 * full * sunVis * weather;
        }
        // 色球暖红边（贴着月轮外缘的一圈细环）
        float chromo = exp(-abs(r - 1.0) * 26.0);
        col += vec3(1.0, 0.33, 0.20) * chromo * 0.52 * smoothstep(0.45, 0.95, cover) * sunVis * weather;
    }

    // ---------- 雨雾降对比 ----------
    float l = dot(col, vec3(0.2126, 0.7152, 0.0722));
    col = mix(col, vec3(l) * vec3(0.86, 0.90, 0.97), rain * 0.55);
    col *= 1.0 - 0.16 * rain;

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
