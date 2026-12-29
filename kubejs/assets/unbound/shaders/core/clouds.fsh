#version 150

// 主世界体积云 —— 像素体素积云（8×8×8 格像素块）+ 渲染器级体积光照
//   形态：体素 DDA 沿视线穿过 72 格厚的云层，首个实体体素即不透明
//         → 云是像素方块堆出来的积云，轮廓是干净的像素阶梯，不是圆滑气团
//   光照：入面法线包裹漫反射（顶面亮/侧面受光/底面阴影）+ 朝太阳 5 步自阴影
//         + 面外双环 AO（拐角台阶式衰减）+ 薄处透光（云底薄边透亮、厚核沉下去）
//         + 薄处多次散射漏光（夕阳暖边）+ 天空/地面环境光 + 雨天去饱和压暗
//   输出：预乘 alpha（Java 侧 blend: ONE, ONE_MINUS_SRC_ALPHA），
//         gl_FragDepth 写首个可见体素深度 → 硬件深度测试直接处理山体/建筑遮挡
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 ColorModulator;
uniform float CamX;
uniform float CamY;
uniform float CamZ;
uniform float SunX;
uniform float SunY;
uniform float SunZ;
uniform float CloudTime;     // 秒（level time ticks / 20）
uniform float CloudBase;     // 云底高度（主世界原版逻辑高度 192）
uniform float CloudRange;    // 最远绘制距离（格）
uniform float RainAmount;    // 0..1

in vec2 vNdc;
out vec4 fragColor;

const float CELL = 8.0;       // 水平像素块边长（格）
const float CELL_Y = 8.0;     // 垂直像素块高（格）——立方体像素块
const float LAYERS = 9.0;     // 云层体素层数：9 * 8 = 72 格厚
const int MAX_STEPS = 96;
const int LIGHT_STEPS = 5;    // 自阴影步数
const float LIGHT_STEP = 10.0; // 朝太阳方向每步（格）

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}
float hash13(vec3 p3) {
    p3 = fract(p3 * 0.1031);
    p3 += dot(p3, p3.zyx + 31.32);
    return fract((p3.x + p3.y) * p3.z);
}
float vnoise2(vec2 p) {
    vec2 i = floor(p); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
    float a = hash12(i), b = hash12(i + vec2(1.0, 0.0)), c = hash12(i + vec2(0.0, 1.0)), d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}
float vnoise3(vec3 p) {
    vec3 i = floor(p); vec3 f = fract(p); f = f * f * (3.0 - 2.0 * f);
    float a = mix(hash13(i), hash13(i + vec3(1.0, 0.0, 0.0)), f.x);
    float b = mix(hash13(i + vec3(0.0, 1.0, 0.0)), hash13(i + vec3(1.0, 1.0, 0.0)), f.x);
    float c = mix(hash13(i + vec3(0.0, 0.0, 1.0)), hash13(i + vec3(1.0, 0.0, 1.0)), f.x);
    float d = mix(hash13(i + vec3(0.0, 1.0, 1.0)), hash13(i + vec3(1.0, 1.0, 1.0)), f.x);
    return mix(mix(a, b, f.y), mix(c, d, f.y), f.z);
}
float coverAt(vec2 p) {
    float c1 = vnoise2(p * 0.082 + vec2(3.1, 9.7));
    float c2 = vnoise2(p * 0.190 + vec2(17.3, 5.1));
    return c1 * 0.64 + c2 * 0.36 + RainAmount * (0.14 + 0.05 * c2);
}
float shapeAt(vec3 p) {
    float s1 = vnoise3(p * 0.112 + vec3(1.7, 9.2, 4.4));
    float s2 = vnoise3(p * 0.260 + vec3(8.3, 2.8, 6.1));
    return s1 * 0.78 + s2 * 0.22;
}
float densityAt(vec3 p) {
    if (p.y < 0.0 || p.y >= LAYERS) return 0.0;
    float cover = coverAt(p.xz);
    float base = (cover - 0.575) * 2.55;
    float h = (p.y + 0.5) / LAYERS;
    // 性能：shape 最大为 1，先按上界剔除整格空气——不可能是实体（密度 < 0.45）时
    // 直接返回 0，跳过最贵的两次 3D 噪声（画面结果逐像素不变，只是少算空体素）
    if (base - h * 1.30 + 1.195 < 0.075) {
        return 0.0;
    }
    float shape = shapeAt(p);
    float raw = base + (shape - 0.5) * 2.05 - h * 1.30 + 0.17;
    return clamp(raw * 6.0, 0.0, 1.0);
}
float densityCell(ivec3 c) {
    if (c.y < 0 || c.y >= int(LAYERS)) return 0.0;
    return densityAt(vec3(c) + 0.5);
}

void main() {
    vec3 viewDir = normalize(vec3(vNdc.x / ProjMat[0][0], vNdc.y / ProjMat[1][1], -1.0));
    vec3 dir = normalize(transpose(mat3(ModelViewMat)) * viewDir);
    vec3 sunDir = normalize(vec3(SunX, SunY, SunZ));
    float sunUp = sunDir.y;
    float rain = clamp(RainAmount, 0.0, 1.0);
    float dayF = smoothstep(-0.14, 0.14, sunUp);
    float lowSun = 1.0 - smoothstep(-0.02, 0.36, sunUp);

    vec3 sunCol = mix(vec3(1.0, 0.96, 0.89), vec3(1.0, 0.44, 0.18), lowSun);
    sunCol *= mix(0.05, 1.0, smoothstep(-0.14, 0.08, sunUp));
    vec3 skyAmb = mix(vec3(0.070, 0.095, 0.160), vec3(0.43, 0.53, 0.71), dayF);
    skyAmb = mix(skyAmb, vec3(0.44, 0.31, 0.42), lowSun * dayF * 0.50);
    vec3 bounce = mix(vec3(0.060, 0.075, 0.110), vec3(0.36, 0.39, 0.42), dayF);
    float sunL = dot(sunCol, vec3(0.299, 0.587, 0.114));
    sunCol = mix(sunCol, vec3(sunL), rain * 0.70) * (1.0 - 0.55 * rain);
    skyAmb = mix(skyAmb, vec3(0.25, 0.27, 0.31) * mix(0.30, 1.0, dayF), rain * 0.72);
    bounce = mix(bounce, vec3(0.19, 0.20, 0.22) * mix(0.25, 1.0, dayF), rain * 0.70);

    vec2 drift = vec2(CloudTime * 2.2, CloudTime * 1.15) / CELL;
    vec3 latO = vec3(CamX / CELL + drift.x, (CamY - CloudBase) / CELL_Y, CamZ / CELL + drift.y);
    vec3 latD = vec3(dir.x / CELL, dir.y / CELL_Y, dir.z / CELL);

    float slabH = LAYERS * CELL_Y;
    float t0 = 0.0, t1 = CloudRange;
    if (abs(dir.y) < 1.0e-6) {
        if (CamY < CloudBase || CamY > CloudBase + slabH) discard;
    } else {
        float ta = (CloudBase - CamY) / dir.y;
        float tb = (CloudBase + slabH - CamY) / dir.y;
        t0 = max(t0, min(ta, tb));
        t1 = min(t1, max(ta, tb));
    }
    if (t0 >= t1) discard;

    vec3 lp = latO + latD * t0;
    ivec3 c = ivec3(floor(lp));
    vec3 frac = lp - vec3(c);
    vec3 tDelta = vec3(1.0e9), tMax = vec3(1.0e9);
    if (latD.x > 1.0e-7) { tDelta.x = 1.0 / latD.x; tMax.x = t0 + (1.0 - frac.x) / latD.x; }
    else if (latD.x < -1.0e-7) { tDelta.x = -1.0 / latD.x; tMax.x = t0 + frac.x / (-latD.x); }
    if (latD.y > 1.0e-7) { tDelta.y = 1.0 / latD.y; tMax.y = t0 + (1.0 - frac.y) / latD.y; }
    else if (latD.y < -1.0e-7) { tDelta.y = -1.0 / latD.y; tMax.y = t0 + frac.y / (-latD.y); }
    if (latD.z > 1.0e-7) { tDelta.z = 1.0 / latD.z; tMax.z = t0 + (1.0 - frac.z) / latD.z; }
    else if (latD.z < -1.0e-7) { tDelta.z = -1.0 / latD.z; tMax.z = t0 + frac.z / (-latD.z); }
    ivec3 istep = ivec3(sign(latD));
    vec3 N = vec3(0.0, dir.y > 0.0 ? -1.0 : 1.0, 0.0);

    float t = t0;
    bool hit = false;
    float tHit = 0.0;
    for (int i = 0; i < MAX_STEPS; i++) {
        float tNext = min(min(tMax.x, tMax.y), tMax.z);
        tNext = min(tNext, t1);
        float d = densityCell(c);
        if (d > 0.5) {
            hit = true;
            tHit = t;
            break;
        }
        if (tNext >= t1 - 1.0e-4) break;
        t = tNext;
        if (tMax.x <= tMax.y && tMax.x <= tMax.z) { c.x += istep.x; tMax.x += tDelta.x; N = vec3(-float(istep.x), 0.0, 0.0); }
        else if (tMax.y <= tMax.z) { c.y += istep.y; tMax.y += tDelta.y; N = vec3(0.0, -float(istep.y), 0.0); }
        else { c.z += istep.z; tMax.z += tDelta.z; N = vec3(0.0, 0.0, -float(istep.z)); }
    }
    if (!hit) discard;

    // 太阳方向自阴影（体素格步进，软过渡）
    float sunVis = smoothstep(-0.10, 0.05, sunUp);
    float mu0 = max(dot(dir, sunDir), 0.0);
    float phase0 = 0.55 + 0.45 * pow(mu0, 6.0);
    vec3 lstep = vec3(SunX / CELL, SunY / CELL_Y, SunZ / CELL) * LIGHT_STEP;
    float tau = 20.0;
    if (sunVis > 0.001) {
        tau = 0.0;
        vec3 cp = vec3(c) + 0.5;
        for (int k = 1; k <= LIGHT_STEPS; k++) {
            tau += densityAt(cp + lstep * float(k)) * LIGHT_STEP * 0.045;
        }
    }
    float sunAmt = (exp(-tau) * 0.72 + exp(-tau * 0.34) * 0.30 + exp(-tau * 0.11) * 0.14) * sunVis;

    // 面光照：包裹漫反射
    float ndl = dot(N, sunDir);
    float wrap = clamp((ndl + 0.30) / 1.30, 0.0, 1.0);
    float hf = (float(c.y) + 0.5) / LAYERS;
    // 面外双环邻域 AO（像素块拐角/云底深处变暗，两圈台阶式衰减 → 云团体积感）
    ivec3 nc = c + ivec3(N);
    bool yFace = abs(N.y) > 0.5;
    bool xFace = abs(N.x) > 0.5;
    float s1 = 0.0;
    float s2 = 0.0;
    for (int a = -1; a <= 1; a++) {
        for (int b = -1; b <= 1; b++) {
            if (a == 0 && b == 0) continue;
            ivec3 off = yFace ? ivec3(a, 0, b) : (xFace ? ivec3(0, b, a) : ivec3(a, b, 0));
            s1 += step(0.45, densityCell(nc + off));
        }
    }
    for (int k = 0; k < 8; k++) {
        int a = (k == 0 || k == 4 || k == 5) ? 2 : ((k == 1 || k == 6 || k == 7) ? -2 : 0);
        int b = (k == 2 || k == 4 || k == 6) ? 2 : ((k == 3 || k == 5 || k == 7) ? -2 : 0);
        ivec3 off = yFace ? ivec3(a, 0, b) : (xFace ? ivec3(0, b, a) : ivec3(a, b, 0));
        s2 += step(0.45, densityCell(nc + off));
    }
    s1 /= 8.0;
    s2 /= 8.0;
    float ao = 1.0 - 0.34 * s1 - 0.16 * s2;

    // 云体薄处透光：沿 -N 向云内数 4 格实体，越薄越亮（云底薄边被天空/阳光透亮，厚核心沉下去）
    float thick = 0.0;
    for (int k = 1; k <= 4; k++) {
        thick += step(0.45, densityCell(c - ivec3(N) * k));
    }
    float thinGlow = exp(-thick * 0.36);

    float upFace = N.y * 0.5 + 0.5;
    vec3 ambFace = (skyAmb * (0.44 + 0.56 * upFace) + bounce * (1.0 - upFace) * 0.30) * ao;
    ambFace *= (0.86 + 0.28 * hf) * (0.74 + 0.42 * thinGlow);
    float sunDiff = sunAmt * wrap * (0.72 + 0.42 * max(N.y, 0.0) + 0.10);
    // 薄处多次散射漏光（背光面也有暖色透光）
    vec3 leak = sunCol * (sunAmt * (0.08 + 0.22 * thinGlow) * (0.55 + 0.45 * phase0));
    vec3 light = sunCol * sunDiff * 1.22 * mix(1.0, ao, 0.35) + ambFace + leak;
    vec3 col = vec3(0.94) * light;
    col = 1.0 - exp(-col * 1.30);

    // ---- 大气消隐（远处融入地平线天色）+ 远距离淡出
    float fog = 1.0 - exp(-tHit * 0.00105);
    vec3 horDay = mix(vec3(0.50, 0.69, 0.92), vec3(0.86, 0.43, 0.23), lowSun * 0.85);
    vec3 fogCol = mix(vec3(0.004, 0.007, 0.017), horDay, dayF);
    fogCol = mix(fogCol, dot(fogCol, vec3(0.3, 0.5, 0.2)) * vec3(0.76, 0.80, 0.88), rain * 0.55) * (1.0 - 0.22 * rain);
    float farFade = smoothstep(CloudRange, CloudRange * 0.70, tHit);
    col = mix(col, fogCol, fog * 0.88);
    float alpha = farFade;
    // 雨天降饱和压暗
    float lum = dot(col, vec3(0.2126, 0.7152, 0.0722));
    col = mix(col, lum * vec3(0.76, 0.80, 0.88), rain * 0.50) * (1.0 - 0.26 * rain);
    if (alpha < 0.006) {
        discard;
    }

    // ---- 首个可见体素的深度（硬件深度测试遮挡山体/建筑）
    vec3 vpos = mat3(ModelViewMat) * (dir * tHit);
    vec4 clip = ProjMat * vec4(vpos, 1.0);
    gl_FragDepth = clamp((clip.z / clip.w) * 0.5 + 0.5, 0.0, 1.0);

    float a = clamp(alpha, 0.0, 1.0);
    fragColor = vec4(max(col * ColorModulator.rgb, vec3(0.0)) * a, a);
}
