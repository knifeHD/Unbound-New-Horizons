#version 150

// 月球维度 3D 天空盒（全屏远场着色）：
//   Sampler0 地球昼面 + Sampler1 夜面城市灯 + Sampler2 云层（三张 128x64 像素等距柱状贴图，NEAREST 采样）
//   像素味来自贴图与方形星点；真实环境感来自渲染器：逐像素射线重建、球面光照、柔化晨昏线、
//   临边大气散射、夜面沉入深空、太阳临边昏暗/眩光/星芒、地球挡日时的本影-半影与色球环。
uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 ColorModulator;
uniform float SunX;
uniform float SunY;
uniform float SunZ;
uniform float EarthX;
uniform float EarthY;
uniform float EarthZ;
uniform float SkyTime;
uniform float EarthSpin;

in vec2 vNdc;
in vec2 vUv;
in vec4 vColor;
out vec4 fragColor;

const float PI = 3.14159265358979;
const float SUN_R = 0.030;      // 太阳视半径（弧度，略放大便于观看）
const float EARTH_R = 0.195;    // 地球视半径（弧度）：约 22.3° 直径，默认 70° FOV 下约占画面高度 ~28-30%（约 1/4）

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

// 程序化星野：方向空间三维晶格，切比雪夫距离 → 方形像素星点
float fbm3(vec3 p) {
    float sum = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 4; i++) {
        sum += amp * vnoise(p);
        p = p * 2.03 + vec3(13.1, 7.7, 3.9);
        amp *= 0.5;
    }
    return sum;
}

// 2026-12-24：月球天空盒加入与火星同款的「密集繁星 + 银河带」——月球无大气，
// 星点更清晰不闪烁、银河更明显更亮（强度约为火星的 2 倍以上，银河带也更宽）。
vec3 starPixelLayer(vec3 d, float scale, float seed, float thresh, float size, float bright, float t) {
    vec3 p = d * scale;
    vec3 cell = floor(p);
    vec3 f = fract(p);
    vec3 rnd = hash33(cell + vec3(seed * 13.17, seed * 7.31, seed * 3.73));
    vec3 sp = vec3(0.27) + 0.46 * rnd;
    vec3 dd = abs(f - sp);
    float dist = max(dd.x, max(dd.y, dd.z));
    float core = 1.0 - smoothstep(size * 0.42, size, dist);
    float pick = hash13(cell * 1.37 + seed * 9.71);
    float star = step(thresh, pick) * core;
    float tw = 0.985 + 0.015 * sin(t * (1.1 + rnd.x * 2.2) + rnd.y * 43.0);
    vec3 tint = mix(vec3(0.66, 0.79, 1.0), vec3(1.0, 0.88, 0.70), rnd.z * rnd.z);
    tint = mix(tint, vec3(1.0, 0.70, 0.52), step(0.93, rnd.z));
    float mag = (0.46 + 0.78 * rnd.z) * (0.55 + 0.45 * rnd.x);
    return tint * (star * tw * bright * mag);
}

vec3 stars(vec3 d, float t) {
    // 与火星同款但更密更亮：月球无大气消光，暗星也能看清（阈值比火星低约 0.012~0.016，亮度约 1.2 倍）
    vec3 col = vec3(0.0);
    col += starPixelLayer(d, 110.0, 1.3, 0.946, 0.215, 1.55, t);
    col += starPixelLayer(d, 170.0, 2.7, 0.941, 0.205, 1.15, t);
    col += starPixelLayer(d, 250.0, 3.9, 0.938, 0.195, 0.84, t);
    col += starPixelLayer(d, 360.0, 5.2, 0.936, 0.190, 0.62, t);
    col += starPixelLayer(d, 500.0, 6.8, 0.939, 0.180, 0.46, t);
    return col;
}

// 月球天空的同款银河带（比火星更宽、更亮、更清晰；保留暗尘带层次）
vec3 milkyWayMoon(vec3 d, float t) {
    vec3 bandN = normalize(vec3(0.42, 0.36, -0.83));
    vec3 centerDir = normalize(vec3(0.30, -0.52, -0.80));
    float lat = dot(d, bandN);
    float band = exp(-(lat * lat) / (0.178 * 0.178));
    float halo = exp(-(lat * lat) / (0.46 * 0.46));
    float toC = max(dot(d, centerDir) * 0.5 + 0.5, 0.0);
    float center = pow(toC, 2.2);
    float n1 = fbm3(d * 4.2 + vec3(1.3, 2.1, 0.7));
    float n2 = fbm3(d * 8.7 + vec3(4.7, 0.3, 2.2));
    float n3 = fbm3(d * 17.5 + vec3(8.1, 4.4, 1.9));
    float clouds = smoothstep(0.35, 0.78, n1 * 0.55 + n2 * 0.30 + n3 * 0.15);
    float fine = smoothstep(0.40, 0.82, n2 * 0.6 + n3 * 0.4);
    float lane = exp(-pow((lat + 0.012) / 0.038, 2.0));
    float lane2 = exp(-pow((lat - 0.060) / 0.028, 2.0)) * 0.55;
    float dustCloud = smoothstep(0.43, 0.68, fbm3(d * 6.8 + vec3(9.0, 3.0, 5.0)));
    float dust = clamp((lane + lane2) * dustCloud * 0.66, 0.0, 0.44);
    vec3 cool = vec3(0.58, 0.67, 0.86);
    vec3 warm = vec3(0.94, 0.84, 0.66);
    vec3 col = mix(cool, warm, clamp(center * 0.86 + clouds * 0.25, 0.0, 1.0));
    float inten = band * (0.46 + 0.50 * clouds) * (0.56 + 0.50 * center) + halo * 0.13 + band * fine * 0.08;
    inten *= (1.0 - dust);
    // 月球无大气 → 银河比火星更明显更亮（更宽、更清晰），但压制高亮峰值避免糊成光污染/过曝发白
    col *= inten * 1.02;
    float pk = max(col.r, max(col.g, col.b));
    col /= 1.0 + 0.42 * pk;
    // 银河内部细腻星尘（克制颗粒）
    float grain = hash13(floor(d * 420.0)) * step(0.90, hash13(floor(d * 240.0) + 7.3));
    col += vec3(0.78, 0.82, 0.92) * grain * band * 0.15 * (1.0 - dust);
    // 银河带内额外嵌入的细腻密星（比火星稍多）
    col += starPixelLayer(d, 320.0, 10.4, 0.930, 0.185, 0.24, t) * (0.35 + band * 0.95);
    return col;
}

void main() {
    // 裁剪空间 → 视空间 → 世界（天球）方向
    vec3 viewDir = normalize(vec3(vNdc.x / ProjMat[0][0], vNdc.y / ProjMat[1][1], -1.0));
    vec3 dir = normalize(transpose(mat3(ModelViewMat)) * viewDir);

    vec3 sunDir = normalize(vec3(SunX, SunY, SunZ));
    vec3 earthDir = normalize(vec3(EarthX, EarthY, EarthZ));

    // ---------- 深空：极深底色 + 同款银河带/密集繁星（月球无大气 → 更明显更亮） ----------
    vec3 col = vec3(0.0030, 0.0046, 0.0115);
    col += milkyWayMoon(dir, SkyTime);
    col += stars(dir, SkyTime);
    // 极淡星云底纹（保留原月夜深邃感）
    col += vec3(0.010, 0.008, 0.018) * smoothstep(0.58, 0.96, vnoise(dir * 3.1 + vec3(11.0))) * 0.55;

    // ---------- 太阳 ----------
    float cosSun = clamp(dot(dir, sunDir), -1.0, 1.0);
    float sunAng = acos(cosSun);
    float limb = clamp(sunAng / SUN_R, 0.0, 1.0);
    float disc = 1.0 - smoothstep(SUN_R * 0.94, SUN_R * 1.005, sunAng);
    vec3 photosphere = mix(vec3(1.0, 0.99, 0.95), vec3(1.0, 0.72, 0.40), pow(limb, 3.0) * 0.8);
    float g1 = exp(-sunAng * 95.0) * 0.60;
    float g2 = exp(-sunAng * 24.0) * 0.17;
    float g3 = exp(-sunAng * 7.5) * 0.05;
    // 四向星芒：在太阳切平面局部坐标里拉长
    vec3 sright = normalize(cross(vec3(0.0, 1.0, 0.0), sunDir) + vec3(1.0e-5, 0.0, 0.0));
    vec3 sup = cross(sunDir, sright);
    float facing = max(dot(dir, sunDir), 0.0);
    vec2 q = vec2(dot(dir, sright), dot(dir, sup)) / max(facing, 0.02);
    float streak = (exp(-abs(q.y) * 150.0) * exp(-abs(q.x) * 7.0) + exp(-abs(q.x) * 150.0) * exp(-abs(q.y) * 7.0)) * step(0.02, facing);
    streak = min(streak, 1.2);

    // ---------- 地球几何（单位球射线求交；球心在 earthDir 方向、距 1） ----------
    float cosE = clamp(dot(dir, earthDir), -1.0, 1.0);
    float earthAng = acos(cosE);
    float sinR = sin(EARTH_R);
    float sinE2 = max(0.0, 1.0 - cosE * cosE);
    float discr = sinR * sinR - sinE2;

    // 日食：地球挡住太阳光——靠近地球轮廓的像素按本影/半影平滑转暗
    float shadow = smoothstep(EARTH_R, EARTH_R + SUN_R * 1.05, earthAng);
    float rimGlow = exp(-max(earthAng - EARTH_R, 0.0) * 70.0) * step(EARTH_R, earthAng);

    float sunVis = disc * shadow;
    col = mix(col, photosphere, sunVis);
    col += vec3(1.0, 0.86, 0.66) * (g1 + g2) * mix(0.10, 1.0, shadow);
    col += vec3(1.0, 0.68, 0.42) * g3 * mix(0.18, 1.0, shadow);
    col += vec3(0.88, 0.84, 0.76) * streak * 0.36 * mix(0.04, 1.0, shadow);
    // 日食瞬间的本影边缘暖色色球环（只在地球挡住太阳时亮）
    col += vec3(1.0, 0.36, 0.20) * rimGlow * 0.9 * exp(-sunAng * 4.5);

    // ---------- 地球 ----------
    if (discr > 0.0 && cosE > 0.0) {
        float tHit = cosE - sqrt(discr);
        vec3 N = normalize(dir * tHit - earthDir);

        // 地球固连坐标：先反倾斜 23.4°，再反自转
        float tilt = -0.4084;
        float ct = cos(tilt);
        float st = sin(tilt);
        vec3 Nt = vec3(N.x * ct - N.y * st, N.x * st + N.y * ct, N.z);
        float cs = cos(-EarthSpin);
        float ss = sin(-EarthSpin);
        vec3 Nl = vec3(Nt.x * cs + Nt.z * ss, Nt.y, -Nt.x * ss + Nt.z * cs);
        float lat = asin(clamp(Nl.y, -1.0, 1.0));
        float lon = atan(Nl.x, Nl.z);
        vec2 uv = vec2(lon / (2.0 * PI) + 0.5, 0.5 - lat / PI);

        vec3 albedo = texture(Sampler0, uv).rgb;
        vec3 lights = texture(Sampler1, uv).rgb;
        vec4 cloud = texture(Sampler2, uv);
        vec3 surf = mix(albedo, cloud.rgb, cloud.a * 0.86);

        float ndl = dot(N, sunDir);
        float viewDot = clamp(dot(N, -dir), 0.0, 1.0);
        float fres = pow(1.0 - viewDot, 3.0);
        float day = smoothstep(-0.08, 0.22, ndl);
        float lit = clamp(ndl * 1.12, 0.0, 1.0);
        float term = smoothstep(-0.12, 0.06, ndl) * (1.0 - smoothstep(0.06, 0.34, ndl));

        vec3 sunTint = mix(vec3(1.0, 0.97, 0.92), vec3(1.0, 0.66, 0.40), term * 0.7);
        vec3 dayCol = surf * sunTint * (0.04 + 0.96 * lit) * 1.02;
        // 昼侧大气：越靠临边越被散射成蓝色
        dayCol = mix(dayCol, vec3(0.36, 0.55, 0.92) * (0.15 + 0.85 * lit), fres * 0.55 * day);

        // 夜面：城市灯 + 极弱地表回光，整体几乎沉进深空
        vec3 nightCol = lights * vec3(1.0, 0.78, 0.45) * 0.80 * (1.0 - day) + albedo * 0.012;
        nightCol += vec3(0.035, 0.065, 0.14) * fres * 0.6;

        vec3 earthCol = mix(nightCol, dayCol, day);
        // 大气层临边亮环（瑞利散射）：昼侧最亮，晨昏线暖橙
        vec3 rayScatter = mix(vec3(0.32, 0.56, 1.0), vec3(0.20, 0.42, 0.95), lit);
        earthCol += rayScatter * fres * (0.10 + 0.90 * day) * 0.85;
        earthCol += vec3(1.0, 0.48, 0.30) * fres * term * 0.45;
        // 日食时背光地球外缘的大气透射环
        earthCol += vec3(0.42, 0.62, 1.0) * fres * 0.35 * (1.0 - day) * (1.0 - smoothstep(0.0, 0.15, sunAng));

        col = earthCol;
    } else if (cosE > 0.0) {
        // 未命中地球的射线：地球外层大气晕（面向太阳的一侧更亮）
        float h = max(earthAng - EARTH_R, 0.0) / 0.075;
        float halo = exp(-h * 3.4);
        vec3 perp = dir - earthDir * cosE;
        float pl = length(perp);
        vec3 limbDir = pl > 1.0e-5 ? perp / pl : vec3(0.0);
        float ringLit = smoothstep(-0.55, 0.65, dot(limbDir, sunDir)) * 0.85 + 0.15;
        float front = smoothstep(0.0, 0.22, cosE);
        vec3 haloCol = mix(vec3(0.10, 0.24, 0.80), vec3(0.45, 0.68, 1.0), ringLit);
        col += haloCol * halo * ringLit * front * 0.62;
    }

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
