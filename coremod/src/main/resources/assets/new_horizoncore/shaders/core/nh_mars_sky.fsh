#version 150

// ─────────────────────────────────────────────────────────────────────────────
// 火星维度 3D 天空盒（全屏远场着色，与月球/地球天空盒同一体系）：
//   参考资料：NASA/JPL「What Do Sunrises and Sunsets Look Like on Mars?」与 Curiosity/Spirit/InSight 校准照片：
//     · 白天：细粒氧化铁尘埃散射 → 奶油糖色/黄褐（butterscotch / tan）天空，太阳周围前向散射亮晕；
//     · 日落/日出：太阳附近约 10° 内呈蓝色辉光（微米级尘埃前向散射蓝光），远处转为暗橙粉/尘褐；漫长暮光可延伸到
//       太阳落到地平线下约 30°（约两小时尘散射余晖）；
//     · 夜晚：大气极稀薄（约 6~8 mbar，<1% 地球），星空清晰、不闪烁，可见银河/密集繁星；但尘埃消光使近地平线
//       星等损失 3~4 等（天顶约 1 等），所以地平线附近星空逐渐被尘霭吞没；
//     · 两个火卫：Phobos（平均半径 11.27 km，轨道 9376 km，7h39m 逆升西落、东落、视直径约 0.2° 天顶）与
//       Deimos（6.2 km，23463 km，30h18m 东升西落、视直径约 0.03° 近似亮星点）；按真实轨道角速度绕火星赤道运动；
//     · 地球：内行星，只出现在太阳附近 ±(36°~47°) 的晨昏星位置，极小（真实约 4~30 角秒，这里略放大以便观看），
//       有真实相位变化与蓝白大气边缘。
//   天体位置由 Java 侧按火星日/火星年、倾角、火卫周期、地火会合关系逐帧计算后以方向向量传入。
// ─────────────────────────────────────────────────────────────────────────────
uniform float TanHalfFov;
uniform float Aspect;
uniform vec3 CameraRight;
uniform vec3 CameraUp;
uniform vec3 CameraForward;
uniform vec3 SunDir;
uniform vec3 EarthDir;
uniform float EarthPhaseCos;
uniform float EarthRadius;
uniform float EarthBright;
uniform vec3 PhobosDir;
uniform float PhobosRadius;
uniform vec3 DeimosDir;
uniform float DeimosRadius;
uniform vec3 PoleAxis;
uniform float StarTheta;
uniform float SkyTime;
uniform sampler2D EarthDay;
uniform sampler2D EarthLights;
uniform sampler2D EarthClouds;

in vec2 vNdc;
out vec4 fragColor;

const float PI = 3.14159265358979;
const float SUN_R = 0.00305;      // 火星平均距离太阳视半径（0.1747°，0.35° 直径：真实约为地球 0.53° 的 2/3，比地球看太阳更小）
const float GNP_X = -0.198;       // 银河北极方向（惯性赤道系，与地球同一天球；火星赤道近似共用）
const float GNP_Y = -0.868;
const float GNP_Z = -0.456;
const float GC_X = -0.872;        // 银河中心方向
const float GC_Y = -0.059;
const float GC_Z = 0.485;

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

float fbm(vec3 p) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        s += a * vnoise(p);
        p = p * 2.03 + vec3(13.1, 7.7, 3.9);
        a *= 0.5;
    }
    return s;
}

vec3 rotAxis(vec3 v, vec3 axis, float ang) {
    float c = cos(ang);
    float s = sin(ang);
    return v * c + cross(axis, v) * s + axis * dot(axis, v) * (1.0 - c);
}

// 一层方形像素星点：切比雪夫距离 → 方形像素星点（小核 + 极限星等亮度；不闪烁/仅极轻微振幅）
vec3 starLayer(vec3 q, float scale, float seed, float thresh, float size, float bright) {
    vec3 p = q * scale;
    vec3 cell = floor(p);
    vec3 f = fract(p);
    vec3 rnd = hash33(cell + vec3(seed * 13.17, seed * 7.31, seed * 3.73));
    vec3 sp = vec3(0.30) + 0.40 * rnd;
    vec3 d = abs(f - sp);
    float dist = max(d.x, max(d.y, d.z));
    float core = 1.0 - smoothstep(size * 0.35, size, dist);
    float pick = hash13(cell * 1.37 + seed * 9.71);
    float star = step(thresh, pick) * core;
    float tw = 0.98 + 0.02 * sin(SkyTime * (0.7 + rnd.x * 1.3) + rnd.y * 43.0);
    vec3 tint = mix(vec3(0.72, 0.83, 1.0), vec3(1.0, 0.90, 0.76), rnd.z * rnd.z);
    tint = mix(tint, vec3(1.0, 0.78, 0.62), step(0.94, rnd.z));
    float mag = (0.55 + 0.65 * rnd.z) * (0.60 + 0.40 * rnd.x);
    return tint * (star * tw * bright * mag);
}

// 银河带（惯性天球坐标 q = 本地方向绕天极反向旋转后的方向）：
// 多条恒星云 + 中心核球增亮 + 暗尘带（大裂谷）遮挡；MarsStrength 控制强度（火星较淡）
vec3 milkyWay(vec3 q, float strength) {
    vec3 gnp = normalize(vec3(GNP_X, GNP_Y, GNP_Z));
    vec3 gc = normalize(vec3(GC_X, GC_Y, GC_Z));
    float lat = dot(q, gnp);                 // sin(银纬)
    float band = exp(-(lat * lat) / (0.125 * 0.125));
    float halo = exp(-(lat * lat) / (0.34 * 0.34));
    float toGC = max(dot(q, gc) * 0.5 + 0.5, 0.0);
    float center = pow(toGC, 2.4);
    float n1 = fbm(q * 4.2 + vec3(1.3, 2.1, 0.7));
    float n2 = fbm(q * 8.7 + vec3(4.7, 0.3, 2.2));
    float n3 = fbm(q * 17.0 + vec3(8.1, 4.4, 1.9));
    float clouds = smoothstep(0.34, 0.76, n1 * 0.55 + n2 * 0.30 + n3 * 0.15);
    float fine = smoothstep(0.42, 0.82, n2 * 0.6 + n3 * 0.4);
    // 暗尘带：沿银道面的窄带 + 分叉团块
    float lane = exp(-pow((lat + 0.012) / 0.042, 2.0));
    float lane2 = exp(-pow((lat - 0.050) / 0.030, 2.0)) * 0.55;
    float dustCloud = smoothstep(0.44, 0.68, fbm(q * 6.8 + vec3(9.0, 3.0, 5.0)));
    float dust = clamp((lane + lane2) * dustCloud * 0.80, 0.0, 0.58);
    vec3 cool = vec3(0.57, 0.65, 0.82);
    vec3 warm = vec3(0.88, 0.79, 0.63);
    vec3 col = mix(cool, warm, clamp(center * 0.72 + clouds * 0.24, 0.0, 1.0));
    float inten = band * (0.46 + 0.70 * clouds) * (0.52 + 0.72 * center) + halo * 0.12 + band * fine * 0.12;
    inten *= (1.0 - dust);
    col *= inten * strength;
    // 银河内部很细的星尘颗粒（克制，不花）
    float grain = hash13(floor(q * 420.0)) * step(0.90, hash13(floor(q * 240.0) + 7.3));
    col += vec3(0.74, 0.78, 0.88) * grain * band * 0.10 * strength * (1.0 - dust);
    // 柔和压高光：银河只做含蓄的夜光层次，不形成刺眼的亮斑/光污染
    float pk = max(col.r, max(col.g, col.b));
    col /= 1.0 + 0.25 * pk;
    return col;
}

vec3 nightSky(vec3 D, vec3 q, float extinction) {
    // 2026-12-24 用户反馈：火星夜应「很暗」→ 深黑底、银河/星点亮度收敛（薄大气星点仍清晰）
    vec3 col = vec3(0.0011, 0.0015, 0.0026);
    // 银河（2026-12-25 用户反馈"银河太暗"：从 0.22 提到 0.62；仍比月球 1.02 暗一档，薄大气尘埃消光）
    vec3 mw = milkyWay(q, 0.62);
    col += mw * extinction;
    // 稀疏清晰的星点：少数亮星 + 更暗的暗星，不抢夜空层次（整体提亮约 25%，与银河层次匹配）
    vec3 st = vec3(0.0);
    st += starLayer(q, 120.0, 1.3, 0.966, 0.200, 0.80);
    st += starLayer(q, 185.0, 2.7, 0.962, 0.190, 0.58);
    st += starLayer(q, 270.0, 3.9, 0.960, 0.182, 0.40);
    st += starLayer(q, 380.0, 5.2, 0.959, 0.176, 0.29);
    st += starLayer(q, 520.0, 6.8, 0.961, 0.168, 0.21);
    vec3 gnp = normalize(vec3(GNP_X, GNP_Y, GNP_Z));
    float lat = dot(q, gnp);
    float b = exp(-(lat * lat) / (0.085 * 0.085));
    st += starLayer(q, 320.0, 8.1, 0.951, 0.176, 0.09) * b;
    col += st * extinction;
    // 近地平线尘霭微光（几乎不可见，仅留一点厚度）
    float hz = exp(-max(D.y, 0.0) * 12.0);
    col += vec3(0.008, 0.0055, 0.005) * hz;
    return col;
}

float sunAngle(vec3 D, vec3 sunDir) {
    return acos(clamp(dot(D, sunDir), -1.0, 1.0));
}

// 白天奶油糖/黄褐天空 + 太阳前向散射亮晕
vec3 daySky(vec3 D, vec3 sunDir, float sinAlt) {
    float up = clamp(D.y, 0.0, 1.0);
    float grad = pow(up, 0.50);
    // 2026-12-24：日间奶油糖/黄褐色调整体压暗（去掉过曝亮晕/白雾光污染），保留火星尘霾暖色
    vec3 zenith = vec3(0.30, 0.215, 0.160);
    vec3 mid = vec3(0.46, 0.345, 0.255);
    vec3 horizon = vec3(0.60, 0.465, 0.345);
    float high = smoothstep(0.0, 1.0, sinAlt);
    vec3 col = mix(horizon, mid, smoothstep(0.0, 0.42, grad));
    col = mix(col, zenith, smoothstep(0.34, 1.0, grad));
    float sa = sunAngle(D, sunDir);
    // 尘埃前向散射：只留太阳近旁人眼可见的小范围柔和米黄晕（不再铺满半个天空）
    float aureole = exp(-sa * 14.0) * 0.16 + exp(-sa * 36.0) * 0.20 + exp(-sa * 90.0) * 0.42;
    vec3 glowTint = vec3(1.0, 0.88, 0.70);
    col += glowTint * aureole * (0.55 + 0.45 * high);
    // 靠地平线的尘霭带（略暖、不过亮）
    float haze = exp(-up * 7.5);
    col = mix(col, vec3(0.64, 0.49, 0.37) + glowTint * aureole * 0.30, haze * 0.24);
    return col * (0.78 + 0.22 * high);
}

// 日落/日出/漫长暮光：尘褐橙粉底 + 太阳周围蓝色前向散射辉光
vec3 duskSky(vec3 D, vec3 sunDir, float sinAlt, float sunBelow) {
    float up = clamp(D.y, 0.0, 1.0);
    float grad = pow(up, 0.45);
    float sa = sunAngle(D, sunDir);
    // 太阳高度越低，地平线霞光越红暗；日落后余晖由高空尘散射维持
    float low = 1.0 - smoothstep(-0.02, 0.30, sinAlt);        // 1 = 贴地平线/已落
    float nightFall = 1.0 - smoothstep(-0.50, -0.02, sinAlt); // 日落后逐渐熄灭
    vec3 horizon = mix(vec3(0.73, 0.49, 0.35), vec3(0.46, 0.27, 0.19), low);
    vec3 zenith = mix(vec3(0.275, 0.21, 0.20), vec3(0.105, 0.095, 0.115), low);
    vec3 col = mix(horizon, zenith, grad);
    // 太阳方位的地平霞光（朝日方向更亮更橙红）
    float az = exp(-pow(sa / 0.95, 1.6));
    col += vec3(0.46, 0.21, 0.10) * az * (1.0 - nightFall) * 0.48;
    // 蓝色前向散射辉光：紧贴太阳周围（约 5°~12°）的冰蓝/天蓝光斑，日落时最显眼
    float blueWide = exp(-pow(sa / 0.16, 1.60));
    float blueCore = exp(-pow(sa / 0.065, 1.50));
    float blueTight = exp(-sa * 130.0);
    vec3 blueCol = vec3(0.26, 0.44, 0.88) * blueWide * 0.48
                 + vec3(0.46, 0.68, 0.96) * blueCore * 0.52
                 + vec3(0.82, 0.92, 1.0) * blueTight * 0.42;
    float blueAmt = smoothstep(-0.16, -0.02, sinAlt) * (1.0 - smoothstep(0.10, 0.32, sinAlt));
    col = mix(col, blueCol + col * 0.16, clamp(blueWide * blueAmt * 0.85, 0.0, 0.80));
    col += blueCol * blueAmt * 0.50;
    // 尘埃消光：日落后整体迅速压暗（长暮光只留贴地平线的暗余晖，夜晚迅速变黑）
    col *= (1.0 - 0.78 * nightFall);
    return col;
}

// 太阳本体（小太阳 + 临边昏暗 + 贴合大气状态的眩光）
vec3 drawSun(vec3 col, vec3 D, vec3 sunDir, float sinAlt) {
    float sa = sunAngle(D, sunDir);
    float limb = clamp(sa / SUN_R, 0.0, 1.0);
    float disc = 1.0 - smoothstep(SUN_R * 0.93, SUN_R * 1.03, sa);
    vec3 photosphere = mix(vec3(1.0, 0.985, 0.94), vec3(1.0, 0.78, 0.55), pow(limb, 3.0) * 0.65);
    // 白天尘埃 aureole；低空偏蓝白
    float dayAmt = smoothstep(-0.06, 0.16, sinAlt);
    float lowAmt = 1.0 - smoothstep(0.04, 0.30, sinAlt);
    // 2026-12-24：太阳视半径 SUN_R=0.00315 rad（0.18°，火星上真实约 0.35° 直径，为地球的 2/3，比地球更小）；
    // 原来大范围眩光让太阳看起来“比地球还大”，收敛成贴盘面的小光晕。
    float glowNear = exp(-sa * 260.0) * 0.55 + exp(-sa * 90.0) * 0.14 + exp(-sa * 30.0) * 0.04;
    vec3 warmGlow = vec3(1.0, 0.90, 0.74);
    vec3 coolGlow = vec3(0.66, 0.82, 1.0);
    vec3 glowCol = mix(warmGlow, coolGlow, lowAmt * 0.85);
    float visible = smoothstep(-0.015, 0.02, sunDir.y);
    col = mix(col, photosphere, disc * visible);
    col += glowCol * glowNear * visible * (0.45 + 0.55 * dayAmt);
    // 低空蓝色晕圈（约 6°）小范围柔和提亮
    col += vec3(0.30, 0.52, 0.92) * exp(-pow(sa / 0.10, 1.6)) * lowAmt * visible * 0.12;
    return col;
}

// 地球：极小、蓝白亮点/小圆面，按真实相位余弦打光，带大气边缘与很淡的外晕
vec4 drawEarth(vec3 D, vec3 earthDir, vec3 sunDir, float phaseCos, float radiusRad, float bright,
               float poleTheta, float vis) {
    vec3 col = vec3(0.0);
    float cosE = dot(D, earthDir);
    float ang = acos(clamp(cosE, -1.0, 1.0));
    if (cosE <= 0.0 || earthDir.y < -0.02) {
        return vec4(0.0, 0.0, 0.0, 0.0);
    }
    float sinR = sin(radiusRad);
    float sinE2 = max(0.0, 1.0 - cosE * cosE);
    float discr = sinR * sinR - sinE2;
    float halo = exp(-max(ang - radiusRad, 0.0) * 42.0) * 0.36 + exp(-max(ang - radiusRad, 0.0) * 140.0) * 0.35;
    float discAlpha = 0.0;
    if (discr > 0.0) {
        float tHit = cosE - sqrt(discr);
        vec3 N = normalize(D * tHit - earthDir);
        // 本地法线 → 惯性天球系 → 经纬 UV
        vec3 qn = rotAxis(N, normalize(PoleAxis), poleTheta);
        float lat = asin(clamp(qn.z * -1.0, -1.0, 1.0));
        float lon = atan(qn.x, qn.y);
        vec2 uv = vec2(lon / (2.0 * PI) + 0.5, 0.5 - lat / PI);
        vec3 albedo = texture(EarthDay, uv).rgb;
        vec3 lights = texture(EarthLights, uv).rgb;
        vec4 cloud = texture(EarthClouds, uv);
        vec3 surf = mix(albedo, cloud.rgb, cloud.a * 0.86);
        // 光照方向 L：使可见受光比例 = (1+cosα)/2，亮面朝向太阳一侧
        vec3 viewV = -earthDir; // 地球 → 观察者
        vec3 tangent = normalize(sunDir - earthDir * dot(sunDir, earthDir) + vec3(1.0e-5));
        float sinPhase = sqrt(max(0.0, 1.0 - phaseCos * phaseCos));
        vec3 L = normalize(viewV * phaseCos + tangent * sinPhase);
        float ndl = dot(N, L);
        float dayf = smoothstep(-0.06, 0.22, ndl);
        float lit = clamp(ndl * 1.12 + 0.04, 0.0, 1.0);
        vec3 dayCol = surf * vec3(1.0, 0.98, 0.94) * lit;
        vec3 nightCol = lights * vec3(1.0, 0.80, 0.48) * 0.55 + albedo * 0.015;
        vec3 ec = mix(nightCol, dayCol, dayf);
        // 蓝白大气临边
        float viewDot = clamp(dot(N, viewV), 0.0, 1.0);
        float fres = pow(1.0 - viewDot, 2.6);
        ec += vec3(0.34, 0.56, 1.0) * fres * (0.35 + 0.65 * dayf) * 0.75;
        col = ec * bright;
    }
    col += vec3(0.52, 0.70, 1.0) * halo * (0.45 + 0.55 * clamp((1.0 + phaseCos) * 0.5, 0.0, 1.0)) * bright * 0.65;
    col *= vis;
    float a = clamp(max(max(col.r, col.g), col.b) * 1.2, 0.0, 1.0);
    return vec4(col, a);
}

// 火卫（不规则小土豆）：圆面 + 不规则轮廓 + 陨石坑明暗 + 太阳相位
vec4 drawMoon(vec3 D, vec3 bodyDir, float radiusRad, float kind, float sunVis) {
    vec3 col = vec3(0.0);
    float cosB = dot(D, bodyDir);
    if (cosB <= 0.0 || bodyDir.y < -radiusRad) {
        return vec4(col, 0.0);
    }
    float ang = acos(clamp(cosB, -1.0, 1.0));
    vec3 toBody = normalize(bodyDir);
    vec3 rgt = normalize(cross(vec3(0.0, 1.0, 0.0), toBody) + vec3(1.0e-4, 0.0, 0.0));
    vec3 upv = cross(toBody, rgt);
    vec3 dv = D - toBody * cosB;
    vec2 pq = vec2(dot(dv, rgt), dot(dv, upv)) / max(radiusRad, 1.0e-5);
    float rr = length(pq);
    float th = atan(pq.y, pq.x);
    // 不规则轮廓：Phobos 更土豆（27×22×18 km），Deimos 略圆
    float lump = kind < 0.5
            ? 1.0 + 0.12 * sin(th * 2.0 + 0.6) + 0.085 * sin(th * 3.0 - 1.1) + 0.05 * sin(th * 5.0 + 2.3)
            : 1.0 + 0.055 * sin(th * 2.0 - 0.4) + 0.035 * sin(th * 3.0 + 1.7);
    float shapeMax = lump * 0.92;
    float edgeCov = 1.0 - smoothstep(shapeMax * 0.90, shapeMax, rr);
    if (rr >= shapeMax) {
        // 只保留很淡的光晕（Deimos 更像亮星点）
        float glow = exp(-max(rr - shapeMax, 0.0) * (kind < 0.5 ? 5.0 : 9.0)) * (kind < 0.5 ? 0.06 : 0.16);
        if (glow < 0.002) {
            return vec4(0.0, 0.0, 0.0, 0.0);
        }
        return vec4(vec3(0.72, 0.70, 0.68), clamp(glow * 2.2, 0.0, 1.0) * sunVis);
    }
    float t = rr / max(shapeMax, 1.0e-4);
    float nz = sqrt(max(0.0, 1.0 - t * t));
    vec3 tdir = t > 1.0e-5 ? normalize(dv) : vec3(0.0);
    vec3 N = normalize(toBody * nz + tdir * t);
    float ndl = dot(N, normalize(SunDir));
    float lit = clamp(ndl * 1.18, 0.0, 1.0);
    float shade = 0.045 + lit;
    // 颜色/反照率：Phobos 暗灰碳质，Deimos 稍暖灰褐
    vec3 albedo = kind < 0.5 ? vec3(0.64, 0.59, 0.53) : vec3(0.70, 0.65, 0.58);
    // 陨石坑/明暗斑纹（Phobos 的 Stickney 大坑 + 沟槽）
    vec3 sp = vec3(pq * 2.7, kind * 5.0 + 1.3);
    float mott = fbm(sp * 2.1 + vec3(3.1, 1.7, 0.5));
    float crater = smoothstep(0.44, 0.62, fbm(sp * 4.6 + vec3(7.7, 2.2, 1.1)));
    float groove = kind < 0.5 ? smoothstep(0.55, 0.8, sin(pq.x * 9.0 + fbm(sp * 3.0) * 3.0) * 0.5 + 0.5) * 0.12 : 0.0;
    albedo *= (0.72 + 0.50 * mott);
    albedo *= (1.0 - crater * 0.28);
    albedo *= (1.0 - groove);
    if (kind < 0.5) {
        // Stickney 大坑（位于 Phobos 一侧）
        vec2 cpos = vec2(-0.38, 0.12);
        float cd = length(pq - cpos) / 0.32;
        float pit = 1.0 - smoothstep(0.55, 1.0, cd);
        albedo *= (1.0 - pit * 0.32);
        albedo += vec3(0.08, 0.075, 0.065) * smoothstep(0.85, 1.15, cd) * (1.0 - smoothstep(1.15, 1.4, cd)) * 0.45;
    }
    col = albedo * shade;
    // 轻微边缘压暗
    col *= mix(1.0, 0.58, smoothstep(0.72, 1.0, t));
    return vec4(col, clamp(edgeCov, 0.0, 1.0) * sunVis);
}

void main() {
    vec3 vdir = normalize(vec3(vNdc.x * Aspect * TanHalfFov, vNdc.y * TanHalfFov, -1.0));
    vec3 D = normalize(CameraRight * vdir.x + CameraUp * vdir.y - CameraForward * vdir.z);
    vec3 sunDir = normalize(SunDir);
    float sinAlt = clamp(sunDir.y, -1.0, 1.0);

    // 惯性天球坐标（星空/银河随火星自转绕天极旋转）
    vec3 pole = normalize(PoleAxis + vec3(0.0, 0.0, 1.0e-5));
    vec3 q = rotAxis(D, pole, StarTheta);

    // 2026-12-24：昼夜权重修正 —— 白天覆盖 -3°~+11° 平滑过渡；暮光只在太阳低于地平线约 -10° 内可见，
    // 再低直接进入深黑夜空（原来余晖拖到 -30° 且亮度高，导致“晚上亮得离谱”且看不出昼夜变化）。
    float day = smoothstep(-0.055, 0.19, sinAlt);
    float duskVis = smoothstep(-0.20, 0.01, sinAlt);
    float nightAmt = 1.0 - duskVis;

    // 尘霭消光：越高越通透；近地平线压暗并略偏暖
    float extBase = smoothstep(-0.015, 0.34, D.y);
    float extinction = mix(0.16, 1.0, pow(extBase, 0.70));

    vec3 nightCol = nightSky(D, q, extinction);
    vec3 duskCol = duskSky(D, sunDir, sinAlt, sunDir.y < 0.0 ? 1.0 : 0.0);
    vec3 dayCol = daySky(D, sunDir, sinAlt);

    // 暮光逐渐熄灭 → 夜空；白天完全由日天空覆盖（傍晚压暗后迅速过渡到纯黑夜空）
    vec3 twi = mix(duskCol * (0.35 + 0.65 * duskVis), nightCol, nightAmt);
    vec3 col = mix(twi, dayCol, day);

    // 火卫一 / 火卫二：白天几乎不可见，暮光/夜晚显现
    vec3 sunDirL = sunDir;
    {
        float moonVis = smoothstep(0.0, 0.16, D.y) * (1.0 - 0.93 * day);
        moonVis *= smoothstep(-0.55, -0.10, sinAlt) * 0.55 + 0.45;
        vec3 phDir = normalize(PhobosDir);
        vec3 deDir = normalize(DeimosDir);
        // 火卫附近很淡的散射/眩光（帮助在星空背景中辨认；Deimos 真实视直径仅约 0.03°，呈亮星点）
        float phAng = acos(clamp(dot(D, phDir), -1.0, 1.0));
        float deAng = acos(clamp(dot(D, deDir), -1.0, 1.0));
        float phLit = clamp(dot(phDir, sunDir) * 0.5 + 0.55, 0.30, 1.0);
        float deLit = clamp(dot(deDir, sunDir) * 0.5 + 0.58, 0.32, 1.0);
        // 2026-12-24：半径按真实视直径，光晕同步收紧（不再放大成“大星团”；Deimos 近似亮星点）
        float phGlow = exp(-pow(phAng / max(PhobosRadius * 1.65, 0.0008), 1.8));
        float deGlow = exp(-pow(deAng / max(DeimosRadius * 2.40, 0.00035), 1.7));
        col += vec3(0.68, 0.65, 0.60) * phGlow * 0.10 * phLit * moonVis;
        col += vec3(0.84, 0.82, 0.77) * deGlow * 0.35 * deLit * moonVis;
        vec4 m1 = drawMoon(D, phDir, PhobosRadius, 0.0, moonVis * 1.0);
        vec4 m2 = drawMoon(D, deDir, DeimosRadius, 1.0, moonVis * 1.12);
        col = mix(col, m1.rgb, clamp(m1.a, 0.0, 1.0));
        col = mix(col, m2.rgb, clamp(m2.a, 0.0, 1.0));
    }

    // 地球：只在昏晓/夜晚可见（白天被天空散射淹没），出现在太阳附近的晨昏星位置
    {
        float earthVis = (1.0 - smoothstep(0.01, 0.24, sinAlt)) * (1.0 - day * 0.94);
        earthVis *= smoothstep(-0.01, 0.04, normalize(EarthDir).y);
        if (earthVis > 0.01) {
            vec4 e = drawEarth(D, normalize(EarthDir), sunDir, EarthPhaseCos, EarthRadius, EarthBright,
                    StarTheta, earthVis);
            col = mix(col, e.rgb, clamp(e.a, 0.0, 1.0));
            col += e.rgb * e.a * 0.25;
        }
    }

    // 太阳本体与眩光（最后画，压住附近的地球/星星）
    col = drawSun(col, D, sunDir, sinAlt);

    // 地平线以下：平滑压暗为尘霾地面色（有地形时本来会被挡住；无地形时不出现硬切线）
    float below = 1.0 - smoothstep(-0.20, 0.0, D.y);
    vec3 belowCol = col * 0.26 + vec3(0.018, 0.012, 0.009) * (0.35 + 0.65 * day);
    col = mix(col, belowCol, below);

    // 色调微调 & 防止过曝
    col = clamp(col, 0.0, 1.0);
    // 轻微胶片式柔化高光（不改变像素星点）
    col = col * col * (3.0 - 2.0 * col) * 0.18 + col * 0.82;
    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
