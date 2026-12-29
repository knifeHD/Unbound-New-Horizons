#version 150

// ─────────────────────────────────────────────────────────────────────────────
// 虚空维度三渲二太空场景（像素风，与 HUD / 星图 / 高空地球同一像素语言）
//   · 所有采样按逻辑像素块量化（PixelSize 物理像素/块）→ 天生像素块画面；
//   · 有限色阶 + 4×4 Bayer 有序抖动过渡，无平滑渐变、无软高光；
//   · 深空渐变、分层星野、太阳（3D 等离子球 + 三圈硬边日冕）；
//   · 全部 7 颗天体都是实时 3D 三渲二球体：射线→球面法线→按「天体种子 + 球面坐标」
//     用 3D 值噪声 fBm 实时推演海拔/温度/湿度→生物群系/地貌配色（昼夜晨昏线、海陆、
//     沙漠/草原/森林/苔原/冰盖、火星极冠峡谷、月球月海环形山、金星条带云……），
//     随任务时间自转 → 地表连续动态变化；地球下视角半径随真实轨道高度变化；
//   · 前景赛璐璐火箭仅在 Java 软光栅资源缺失时兜底（ShowRocket=1）。
//   方向坐标：L = (顺行 prograde, 径向向外 radial, 轨道法向 normal)，
//   由世界方向 (x, y, z) 映射为 (z, y, x) —— 世界 +Y=天顶、+Z=顺行、+X=轨道法向。
// ─────────────────────────────────────────────────────────────────────────────
uniform mat4 InvProj;
uniform vec3 CameraRight;
uniform vec3 CameraUp;
uniform vec3 CameraForward;
uniform vec3 SunDir;
uniform vec3 LocalE;
uniform vec3 LocalR;
uniform vec3 LocalN;
uniform vec3 MoonDir;
uniform vec3 MerDir;
uniform vec3 VenDir;
uniform vec3 MarDir;
uniform vec3 CerDir;
uniform float SunAng;
uniform float EarthAng;
uniform float EarthFlat;
uniform sampler2D TexEarth;
uniform sampler2D TexMoon;
uniform sampler2D TexMer;
uniform sampler2D TexVen;
uniform sampler2D TexMar;
uniform sampler2D TexCer;
uniform sampler2D PalAll;
uniform float GainEarth;
uniform float GainMoon;
uniform float GainMer;
uniform float GainVen;
uniform float GainMar;
uniform float GainCer;
uniform float HasEarth;
uniform float HasMoon;
uniform float HasMer;
uniform float HasVen;
uniform float HasMar;
uniform float HasCer;
uniform float MoonAng;
uniform float MerAng;
uniform float VenAng;
uniform float MarAng;
uniform float CerAng;
uniform float Time;
uniform float MissionTime;
uniform float Throttle;
uniform float Burning;
uniform float PitchDeg;
uniform float Kind;
uniform float ShowRocket;
uniform float Plasma;
uniform float NsFade;
uniform float PixelSize;
uniform vec2 ScreenSize;

out vec4 fragColor;

const float PI = 3.14159265359;

float hash11(float n) {
    return fract(sin(n * 127.1) * 43758.5453);
}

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

// ── 3D 值噪声 / fBm（种子 + 球面坐标 → 生物群系与地貌，无极点畸变）────────────
float hash31(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

float vnoise3(vec3 x) {
    vec3 i = floor(x);
    vec3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    float n000 = hash31(i);
    float n100 = hash31(i + vec3(1.0, 0.0, 0.0));
    float n010 = hash31(i + vec3(0.0, 1.0, 0.0));
    float n110 = hash31(i + vec3(1.0, 1.0, 0.0));
    float n001 = hash31(i + vec3(0.0, 0.0, 1.0));
    float n101 = hash31(i + vec3(1.0, 0.0, 1.0));
    float n011 = hash31(i + vec3(0.0, 1.0, 1.0));
    float n111 = hash31(i + vec3(1.0, 1.0, 1.0));
    float a = mix(mix(n000, n100, f.x), mix(n010, n110, f.x), f.y);
    float b = mix(mix(n001, n101, f.x), mix(n011, n111, f.x), f.y);
    return mix(a, b, f.z);
}

float fbm3(vec3 p) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        s += a * vnoise3(p);
        p = p * 2.07 + vec3(13.7, 7.1, 5.3);
        a *= 0.5;
    }
    return s * (1.0 / 0.9375);
}

float fbm3o(vec3 p) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 3; i++) {
        s += a * vnoise3(p);
        p = p * 2.07 + vec3(13.7, 7.1, 5.3);
        a *= 0.5;
    }
    return s * (1.0 / 0.875);
}

float fbm2o(vec3 p) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 2; i++) {
        s += a * vnoise3(p);
        p = p * 2.07 + vec3(13.7, 7.1, 5.3);
        a *= 0.5;
    }
    return s * (1.0 / 0.75);
}

float ridge3(vec3 p) {
    float n = vnoise3(p);
    return 1.0 - abs(n * 2.0 - 1.0);
}

// 环形山场：立方格随机坑 → (坑底暗化, 坑缘亮化)，硬边赛璐璐
vec2 craters(vec3 p, float seed) {
    vec3 g = p * 6.0;
    vec3 cell = floor(g);
    vec3 f = g - cell;
    float r1 = hash31(cell + seed);
    if (r1 > 0.42) {
        vec3 ctr = vec3(0.30) + 0.40 * vec3(hash31(cell + seed + 1.7),
                hash31(cell + seed + 4.3), hash31(cell + seed + 9.1));
        float rad = mix(0.14, 0.30, hash31(cell + seed + 2.9));
        float d = length(f - ctr);
        if (d < rad) {
            return d < rad * 0.62 ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
        }
    }
    return vec2(0.0);
}

vec3 rotAxis(vec3 v, vec3 k, float a) {
    float c = cos(a);
    float s = sin(a);
    return v * c + cross(k, v) * s + k * dot(k, v) * (1.0 - c);
}

// ── 赛璐璐三档明暗（受光 / 中间 / 背光 + Bayer 抖动硬边）────────────────────
vec3 celLight(vec3 albedo, float lit, float dith, vec3 night, vec3 midTint) {
    float dl = lit + dith * 0.10;
    if (dl > 0.56) {
        return albedo;
    }
    if (dl > 0.03) {
        return albedo * 0.56 + midTint;
    }
    return albedo * 0.20 + night;
}

vec2 planetUV(vec3 bp) {
    float lat = asin(clamp(bp.y, -1.0, 1.0));
    float lon = atan(bp.x, bp.z);
    return vec2(lon / (2.0 * PI) + 0.5, 0.5 - lat / PI);
}

// 本地场景基 (顺行 E, 径向 R, 法向 N) → 星系惯性系（与星图同一坐标：+Y 天体自转北极）
vec3 localToWorld(vec3 n) {
    return LocalE * n.x + LocalR * n.y + LocalN * n.z;
}

// 与星图 StarMapScreen/PlanetBiomes.shade 完全一致的三档硬边明暗（λ>0.42 受光 / >-0.08 中间 / 其余背光）
vec3 starShade(vec3 albedo, float lit, float dark, vec3 midTint, vec3 night) {
    if (lit > 0.42) return albedo;
    if (lit > -0.08) return albedo * 0.56 + midTint;
    return albedo * dark + night;
}

// 每帧实时计算的漂移云层/尘暴（与 Java PlanetBiomes.cloudDensity 同公式同色值）：
// 金星硫酸云、火星尘暴；地球在 earthColor 内同样处理；水星/月球/谷神星无大气不变。
vec3 weatherLayer(int id, vec3 bp, vec3 alb) {
    if (id == 2) {
        float n = fbm3(bp * 2.6 + vec3(MissionTime * 0.035, MissionTime * 0.010, 0.0));
        float k = clamp((n - 0.45) / 0.12, 0.0, 1.0) * 0.62;
        return mix(alb, vec3(0.96, 0.88, 0.66), k);
    } else if (id == 5) {
        float n = fbm3(bp * 2.8 + vec3(MissionTime * 0.040, 0.0, MissionTime * 0.018));
        float k = clamp((n - 0.58) / 0.12, 0.0, 1.0) * 0.55;
        return mix(alb, vec3(0.86, 0.63, 0.43), k);
    }
    return alb;
}

// 数据层现算：TexX 是真实种子数据图（R=群系索引 G=真实高度），PalAll 是真实群系基色表（行=天体索引）。
// 每帧实时：群系基色 → 用真实邻域高度差现算坡向明暗 → 叠加 实时漂移云层/尘暴 → 三档明暗。
vec3 mapAlbedo(sampler2D dataTex, int row, vec3 bp, float gain) {
    vec2 uv = planetUV(bp);
    ivec2 sz = textureSize(dataTex, 0);
    vec2 szf = vec2(float(sz.x), float(sz.y));
    ivec2 tc = ivec2(clamp(floor(uv * szf), vec2(0.0), szf - 1.0));
    vec4 dat = texelFetch(dataTex, tc, 0);
    int bi = int(clamp(dat.r * 255.0 + 0.5, 0.0, 255.0));
    vec3 alb = texelFetch(PalAll, ivec2(bi, row), 0).rgb;
    if (gain > 0.0) {
        ivec2 tm = ivec2((tc.x - 1 + sz.x) % sz.x, tc.y);
        ivec2 tp = ivec2((tc.x + 1) % sz.x, tc.y);
        ivec2 tu = ivec2(tc.x, max(tc.y - 1, 0));
        ivec2 td = ivec2(tc.x, min(tc.y + 1, sz.y - 1));
        float hl = texelFetch(dataTex, tm, 0).g;
        float hr = texelFetch(dataTex, tp, 0).g;
        float hu = texelFetch(dataTex, tu, 0).g;
        float hd = texelFetch(dataTex, td, 0).g;
        float slope = ((hr - hl) + (hd - hu)) * 0.5;
        alb *= clamp(1.0 + slope * gain, 0.68, 1.28);
    }
    return alb;
}

// ── 天体表面：真实维度种子数据层（服务端按世界种子采样）每帧现算，缺失时退回程序化 ──
// id：1 水星 2 金星 4 月球 5 火星 6 谷神星（地球单独按「下视」处理，太阳自发光）
vec3 planetColor(int id, vec3 n, vec3 dir, vec3 sunN, float rr, float lit, float dith) {
    // 与星图 PlanetBiomes.fixedLatLon 同一口径：法线先换算到惯性系，再绕天体自转轴 +Y 按同一速率滚动
    // （不再用随视角变化的轴/倾角，否则同一颗星球在星图和虚空的朝向、自转都不同）
    // 与星图 PlanetBiomes 一致：水星/金星/月球/火星/谷神星在飞行坐标系里本身即固连坐标，不自转
    // （否则地图群系与实机落点对不上）；实时动态来自真实任务时间下的云层/尘暴与真实视角位置。
    float rate = 0.0;
    vec3 nw = normalize(localToWorld(n));
    vec3 bp = rotAxis(nw, vec3(0.0, 1.0, 0.0), MissionTime * rate);
    float lat = asin(clamp(bp.y, -1.0, 1.0));
    vec3 alb;
    vec2 ruv = planetUV(bp);

    if (id == 1) {
        if (HasMer > 0.5) {
            alb = mapAlbedo(TexMer, 1, bp, GainMer);
            return starShade(alb, lit, 0.20, vec3(0.020, 0.018, 0.018), vec3(0.022, 0.020, 0.022));
        }
        // 水星：灰褐高地/暗平原 + 环形山（暗坑底/亮坑缘）
        float h = fbm3(bp * 1.9 + vec3(2.3, 8.1, 4.2));
        float tone = fbm3o(bp * 3.4 + vec3(14.0, 2.0, 6.0));
        alb = mix(vec3(0.36, 0.32, 0.29), vec3(0.62, 0.56, 0.49), step(0.47 + dith * 0.06, h));
        if (tone > 0.56) {
            alb = mix(alb, vec3(0.46, 0.40, 0.35), 0.55);
        }
        vec2 cr = craters(bp + 0.37, 3.0);
        alb = mix(alb, alb * 0.58, cr.x);
        alb = mix(alb, vec3(0.80, 0.75, 0.68), cr.y * 0.85);
        vec3 c = celLight(alb, lit, dith, vec3(0.022, 0.020, 0.022), vec3(0.020, 0.018, 0.018));
        if (rr > 0.94) {
            c = vec3(0.035, 0.030, 0.028);
        }
        return c;
    }
    if (id == 2) {
        if (HasVen > 0.5) {
            alb = weatherLayer(2, bp, mapAlbedo(TexVen, 2, bp, GainVen));
            return starShade(alb, lit, 0.20, vec3(0.040, 0.028, 0.012), vec3(0.030, 0.020, 0.010));
        }
        // 金星：浓密硫酸云条带（纬向条带 + 缓慢涡旋）
        vec3 q = vec3(bp.x, bp.y * 3.4, bp.z) * 2.2 + vec3(6.0, 2.0, 11.0);
        float sw = fbm3(q + vec3(MissionTime * 0.012, 0.0, 0.0));
        float band = sw + 0.12 * sin(bp.y * 11.0 + sw * 2.0);
        alb = mix(vec3(0.60, 0.42, 0.20), vec3(0.88, 0.70, 0.38), step(0.42 + dith * 0.05, band));
        alb = mix(alb, vec3(0.98, 0.88, 0.62), step(0.60 + dith * 0.05, band));
        vec3 c = celLight(alb, lit, dith, vec3(0.030, 0.020, 0.010), vec3(0.040, 0.028, 0.012));
        if (rr > 0.84) {
            if (rr > 0.935) {
                c = vec3(1.0, 0.84, 0.46);
            } else if (lit > -0.25) {
                c = mix(c, vec3(0.92, 0.68, 0.30), 0.45);
            }
        }
        if (rr > 0.965) {
            c = vec3(0.20, 0.12, 0.04);
        }
        return c;
    }
    if (id == 4) {
        if (HasMoon > 0.5) {
            alb = mapAlbedo(TexMoon, 4, bp, GainMoon);
            return starShade(alb, lit, 0.20, vec3(0.020, 0.030, 0.050), vec3(0.045, 0.060, 0.105));
        }
        // 月球：亮高地 / 暗月海 + 环形山
        float m = fbm3o(bp * 1.55 + vec3(3.1, 9.2, 4.4));
        alb = mix(vec3(0.30, 0.33, 0.40), vec3(0.76, 0.78, 0.82), step(0.47 + dith * 0.05, m));
        vec2 cr = craters(bp + 0.71, 5.0);
        alb = mix(alb, alb * 0.60, cr.x);
        alb = mix(alb, vec3(0.94, 0.95, 0.97), cr.y * 0.90);
        vec3 c = celLight(alb, lit, dith, vec3(0.045, 0.060, 0.105), vec3(0.020, 0.030, 0.050));
        if (rr > 0.88) {
            c = vec3(0.025, 0.030, 0.060);
        }
        return c;
    }
    if (id == 5) {
        if (HasMar > 0.5) {
            alb = weatherLayer(5, bp, mapAlbedo(TexMar, 5, bp, GainMar));
            return starShade(alb, lit, 0.20, vec3(0.030, 0.018, 0.014), vec3(0.035, 0.020, 0.016));
        }
        // 火星：锈红高地 / 暗玄武岩 + 赤道峡谷暗带 + 极冠冰盖
        float h = fbm3(bp * 1.7 + vec3(4.4, 7.7, 1.2));
        float dk = fbm3o(bp * 3.6 + vec3(15.0, 3.0, 8.0));
        alb = mix(vec3(0.64, 0.30, 0.16), vec3(0.80, 0.45, 0.25), step(0.50 + dith * 0.05, h));
        if (dk > 0.60) {
            alb = vec3(0.36, 0.20, 0.14);
        }
        float latw = lat - 0.06 * sin(bp.x * 5.0 + bp.z * 3.5);
        if (abs(latw) < 0.065 && vnoise3(bp * 2.2 + vec3(1.0, 0.0, 4.0)) > 0.52) {
            alb = vec3(0.30, 0.16, 0.11);
        }
        if (abs(lat) > 1.16) {
            alb = vec3(0.88, 0.86, 0.84);
        } else if (abs(lat) > 1.05) {
            alb = mix(alb, vec3(0.84, 0.78, 0.74), 0.60);
        }
        vec3 c = celLight(alb, lit, dith, vec3(0.035, 0.020, 0.016), vec3(0.030, 0.018, 0.014));
        if (rr > 0.88) {
            if (rr > 0.945) {
                c = vec3(0.92, 0.62, 0.46);
            } else if (lit > -0.30) {
                c = mix(c, vec3(0.84, 0.50, 0.36), 0.38);
            }
        }
        if (rr > 0.972) {
            c = vec3(0.10, 0.035, 0.022);
        }
        return c;
    }
    if (HasCer > 0.5) {
        alb = mapAlbedo(TexCer, 6, bp, GainCer);
        return starShade(alb, lit, 0.20, vec3(0.020, 0.020, 0.022), vec3(0.024, 0.024, 0.028));
    }
    // 谷神星：暗灰碳质表面 + 环形山 + 亮盐斑
    float h = fbm3(bp * 2.1 + vec3(8.8, 2.4, 6.1));
    alb = mix(vec3(0.28, 0.28, 0.30), vec3(0.50, 0.49, 0.47), step(0.47 + dith * 0.05, h));
    vec2 cr = craters(bp + 0.53, 7.0);
    alb = mix(alb, alb * 0.60, cr.x);
    alb = mix(alb, vec3(0.88, 0.88, 0.86), cr.y * 0.80);
    if (hash31(floor(bp * 9.0) + vec3(2.0)) > 0.90) {
        alb = vec3(0.94, 0.94, 0.92);
    }
    vec3 c = celLight(alb, lit, dith, vec3(0.024, 0.024, 0.028), vec3(0.020, 0.020, 0.022));
    if (rr > 0.92) {
        c = vec3(0.040, 0.040, 0.045);
    }
    return c;
}

// ── 太阳：自发光等离子球（米粒组织 3 档硬边 + 黑子 + 临边变暗）──────────────
vec3 sunColor(vec3 n, vec3 dir, float rr, float dith) {
    vec3 tang = abs(dir.y) < 0.92 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 bR = normalize(cross(dir, tang));
    vec3 bU = cross(bR, dir);
    vec3 bp = rotAxis(n, bU, MissionTime * 0.020);
    float g = fbm3(bp * 3.3 + vec3(MissionTime * 0.040, 1.0, 2.0));
    float g2 = vnoise3(bp * 10.0 + vec3(MissionTime * 0.100));
    vec3 c;
    if (g > 0.60) {
        c = vec3(1.0, 0.97, 0.84);
    } else if (g > 0.44) {
        c = vec3(1.0, 0.82, 0.38);
    } else {
        c = vec3(0.95, 0.54, 0.18);
    }
    if (g2 > 0.78) {
        c = vec3(1.0, 0.99, 0.90);
    }
    if (g < 0.33) {
        c = vec3(0.60, 0.22, 0.07);
    }
    if (rr > 0.72) {
        c = mix(c, vec3(1.0, 0.66, 0.26), 0.45 + dith * 0.10);
    }
    if (rr > 0.90) {
        c = vec3(0.70, 0.30, 0.08);
    }
    return c;
}

// ── 地球（下视；真实轨道高度决定角半径）：种子 + 球面坐标 → 生物群系 ──────────
vec3 earthColor(vec3 n, float rr, float lit, float dith) {
    // 与星图完全一致：法线换算到地心惯性系，绕地球自转轴 +Y 按物理自转 −Ω·t 滚动；
    // 贴图就是星图同一张真实种子/群系贴图，同一朝向、同一三档明暗（不再叠加云层/临边改色）
    vec3 nw = normalize(localToWorld(n));
    vec3 bp = rotAxis(nw, vec3(0.0, 1.0, 0.0), -0.00007292116 * MissionTime);
    float lat = asin(clamp(bp.y, -1.0, 1.0));
    if (EarthFlat <= 0.5 && HasEarth > 0.5) {
        vec3 alb = mapAlbedo(TexEarth, 3, bp, GainEarth);
        float cl = fbm3(bp * 3.0 + vec3(MissionTime * 0.050, 0.0, MissionTime * 0.025));
        alb = mix(alb, vec3(0.94, 0.96, 0.99), clamp((cl - 0.53) / 0.08, 0.0, 1.0) * 0.80);
        return starShade(alb, lit, 0.12, vec3(0.020, 0.040, 0.090), vec3(0.008, 0.016, 0.040));
    }
    if (EarthFlat > 0.5) {
        // 平坦世界（超平坦/平台）：整颗地球是同一块平原（微弱草地纹理），没有海洋/陆地分界与夜灯城市
        vec3 alb = vec3(0.29, 0.47, 0.24);
        float grain = fbm3(bp * 7.0 + vec3(3.0, 9.0, 1.0));
        alb *= 0.94 + grain * 0.10;
        float dl = lit + dith * 0.10;
        vec3 c;
        if (dl > 0.58) {
            c = alb;
        } else if (dl > 0.04) {
            c = alb * 0.56 + vec3(0.020, 0.040, 0.090);
        } else {
            c = alb * 0.12 + vec3(0.008, 0.016, 0.040);
        }
        float cl = fbm3o(bp * 2.4 + vec3(MissionTime * 0.012, 3.0, MissionTime * 0.004));
        if (cl > 0.625) {
            c = dl > 0.14 ? vec3(0.93, 0.95, 0.98) : (dl > 0.0 ? vec3(0.40, 0.45, 0.54) : vec3(0.06, 0.09, 0.16));
        }
        float rim = rr + dith * 0.03;
        if (rim > 0.90) {
            if (rim > 0.955) {
                c = vec3(0.55, 0.80, 1.0);
            } else if (dl > -0.22) {
                c = mix(c, vec3(0.36, 0.62, 0.95), 0.38);
            }
        }
        if (rr > 0.978) {
            c = vec3(0.020, 0.030, 0.070);
        }
        return c;
    }
    float elev = fbm3(bp * 1.85 + vec3(11.3, 4.7, 7.9));
    float moist = fbm3o(bp * 3.1 + vec3(31.0, 8.0, 17.0));
    float tmpN = vnoise3(bp * 2.2 + vec3(5.0, 2.0, 9.0));
    float temp = 1.0 - abs(lat) / 1.5708 + (tmpN - 0.5) * 0.22;
    float sea = 0.515;
    bool land = elev > sea;
    float h = clamp((elev - sea) / 0.32, 0.0, 1.0);
    temp -= h * 0.32;
    vec3 alb;
    if (!land) {
        float deep = clamp((sea - elev) / 0.22, 0.0, 1.0);
        alb = deep > 0.42 + dith * 0.06 ? vec3(0.035, 0.155, 0.42) : vec3(0.11, 0.36, 0.62);
        if (temp < 0.16) {
            alb = vec3(0.70, 0.80, 0.88);
        }
    } else {
        if (temp < 0.14) {
            alb = vec3(0.87, 0.91, 0.94);
        } else if (temp < 0.30) {
            alb = vec3(0.40, 0.44, 0.42);
        } else if (moist < 0.32) {
            alb = temp > 0.52 ? vec3(0.78, 0.63, 0.35) : vec3(0.58, 0.52, 0.32);
        } else if (moist < 0.45) {
            alb = vec3(0.40, 0.56, 0.25);
        } else if (moist < 0.60) {
            alb = vec3(0.17, 0.42, 0.19);
        } else {
            alb = vec3(0.075, 0.30, 0.16);
        }
        if (h > 0.62) {
            alb = mix(alb, vec3(0.45, 0.42, 0.39), 0.80);
        }
        if (h > 0.86) {
            alb = vec3(0.88, 0.92, 0.95);
        }
    }
    float dl = lit + dith * 0.10;
    vec3 c;
    if (dl > 0.58) {
        c = alb;
    } else if (dl > 0.04) {
        c = alb * 0.56 + vec3(0.020, 0.040, 0.090);
    } else {
        c = alb * 0.12 + vec3(0.008, 0.016, 0.040);
    }
    // 夜灯（陆地夜间城市灯）
    if (land && dl <= 0.04) {
        float city = hash31(floor(bp * 42.0) + 0.5);
        if (city > 0.925) {
            c = vec3(1.0, 0.82, 0.46);
        }
    }
    // 云层（缓慢漂移）
    float cl = fbm3o(bp * 2.4 + vec3(MissionTime * 0.012, 3.0, MissionTime * 0.004));
    if (cl > 0.625) {
        c = dl > 0.14 ? vec3(0.93, 0.95, 0.98) : (dl > 0.0 ? vec3(0.40, 0.45, 0.54) : vec3(0.06, 0.09, 0.16));
    }
    // 大气临边
    float rim = rr + dith * 0.03;
    if (rim > 0.90) {
        if (rim > 0.955) {
            c = vec3(0.55, 0.80, 1.0);
        } else if (dl > -0.22) {
            c = mix(c, vec3(0.36, 0.62, 0.95), 0.38);
        }
    }
    if (rr > 0.978) {
        c = vec3(0.020, 0.030, 0.070);
    }
    return c;
}

// ── 通用球体绘制：射线→球面法线→着色；圆面外按角距画三圈硬边光晕 ─────────────
void drawBody(vec3 L, int id, vec3 dirV, float ang, vec3 sunN, float dith,
              vec3 h1, vec3 h2, vec3 h3, inout vec3 col) {
    vec3 dir = normalize(dirV);
    float sa = sin(ang);
    float ca = cos(ang);
    float c = dot(L, dir);
    if (c > ca) {
        vec3 tang = abs(dir.y) < 0.92 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
        vec3 bR = normalize(cross(dir, tang));
        vec3 bU = cross(bR, dir);
        vec2 mq = vec2(dot(L, bR), dot(L, bU)) / sa;
        float rr = length(mq);
        vec3 n = normalize(bR * mq.x + bU * mq.y - dir * sqrt(max(0.0, 1.0 - rr * rr)));
        float lit = dot(n, sunN);
        if (id == 0) {
            col = sunColor(n, dir, rr, dith);
        } else {
            col = planetColor(id, n, dir, sunN, rr, lit, dith);
        }
        return;
    }
    if (h1.r + h1.g + h1.b + h2.r + h2.g + h2.b + h3.r + h3.g + h3.b <= 0.0) {
        return;
    }
    float rho = sqrt(max(0.0, 1.0 - c * c)) / sa;
    if (rho < 1.14 + dith * 0.08) {
        col = h1;
    } else if (rho < 1.42 + dith * 0.12) {
        col = h2;
    } else if (rho < 2.30 + dith * 0.18 && h3.r + h3.g + h3.b > 0.0) {
        col = h3;
    }
}

// ── 地球（下视 -径向；角半径随真实轨道高度）─────────────────────────────────
void drawEarth(vec3 L, vec3 sunN, float dith, inout vec3 col) {
    if (EarthAng <= 0.001) {
        return;
    }
    vec3 dir = vec3(0.0, -1.0, 0.0);
    float c = dot(L, dir);
    float ca = cos(EarthAng);
    float cH = cos(min(3.10, EarthAng * 1.06));
    if (c > cH) {
        if (c > ca) {
            vec3 bR = vec3(0.0, 0.0, -1.0);
            vec3 bU = vec3(-1.0, 0.0, 0.0);
            vec2 mq = vec2(dot(L, bR), dot(L, bU)) / sin(EarthAng);
            float rr = length(mq);
            vec3 n = normalize(bR * mq.x + bU * mq.y - dir * sqrt(max(0.0, 1.0 - rr * rr)));
            col = earthColor(n, rr, dot(n, sunN), dith);
        } else {
            float rho = sqrt(max(0.0, 1.0 - c * c)) / sin(EarthAng);
            float t = (rho - 1.0) / 0.06;
            col = t < 0.5 + dith * 0.16 ? vec3(0.42, 0.72, 1.0) : vec3(0.14, 0.32, 0.66);
        }
    }
}

float sdBox(vec2 p, vec2 c, vec2 h) {
    vec2 d = abs(p - c) - h;
    return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0);
}

// 火焰（局部火箭坐标 q=(沿轴 ax, 垂直 pp)；喷口在 ax0，宽度 w0，长度 len）
vec4 flame(vec2 q, float ax0, float w0, float len, float tsec, float seed, float burn) {
    if (burn < 0.5) {
        return vec4(0.0);
    }
    float stepT = floor(tsec * 14.0);
    float fl = 0.84 + 0.16 * hash11(stepT + seed);
    float L = len * fl;
    float d = ax0 - q.x;
    if (d < -0.5 || d > L) {
        return vec4(0.0);
    }
    float dd = clamp(d / L, 0.0, 1.0);
    float jit = (hash11(stepT + seed + 2.0) - 0.5) * 1.5 * dd;
    float y = abs(q.y - jit);
    float w = mix(w0, 0.30, pow(dd, 0.75));
    if (y > w) {
        return vec4(0.0);
    }
    vec3 fc = vec3(1.0, 0.44, 0.10);
    if (y < w * 0.64 && dd < 0.74) fc = vec3(1.0, 0.80, 0.22);
    if (y < w * 0.32 && dd < 0.46) fc = vec3(1.0, 0.97, 0.84);
    return vec4(fc, 1.0);
}
// 前景三渲二火箭（局部坐标 q=(ax 沿轴指向头, pp 垂直)；返回 rgb + a）
vec4 rocketOverlay(vec2 q, float proto, float burning, float thr, float tsec) {
    float bw = mix(2.25, 2.35, proto);
    float b = burning * step(0.02, thr);

    // 1) 尾焰在箭体之后：芯级 + 质子号助推器小尾焰
    vec4 outv = flame(q, -12.0, 2.35, 7.0 + 15.0 * thr, tsec, 1.0, b);
    if (proto > 0.5) {
        vec4 bfl = flame(vec2(q.x, abs(q.y) - (bw + 1.5)), -10.0, 1.1, 5.0 + 10.0 * thr, tsec, 4.0, b);
        if (bfl.a > 0.5 && outv.a < 0.5) {
            outv = bfl;
        }
    }

    // 2) 几何：箭体 + 头锥
    float dB = sdBox(q, vec2(-2.5, 0.0), vec2(7.5, bw));
    float tN = (q.x - 5.0) / 8.5;
    dB = min(dB, max(max(5.0 - q.x, q.x - 13.5), abs(q.y) - bw * (1.0 - tN)));

    float dEng;
    float dFin;
    float dBoost = 1.0E9;
    if (proto < 0.5) {
        float tE = clamp((-10.0 - q.x) / 2.0, 0.0, 1.0);
        dEng = max(max(-12.0 - q.x, q.x + 10.0), abs(q.y) - (1.45 + 0.95 * tE));
        float tF = clamp((-4.0 - q.x) / 6.0, 0.0, 1.0);
        dFin = max(max(-10.0 - q.x, q.x + 4.0), abs(q.y) - (bw + 2.7 * tF));
    } else {
        float tE = clamp((-10.0 - q.x) / 2.0, 0.0, 1.0);
        dEng = max(max(-12.0 - q.x, q.x + 10.0), abs(q.y) - (1.5 + 0.9 * tE));
        float tF = clamp((-8.5 - q.x) / 4.0, 0.0, 1.0);
        dFin = max(max(-12.5 - q.x, q.x + 8.5), abs(q.y) - (bw + 2.0 * tF));
        float ay = abs(q.y);
        dBoost = sdBox(vec2(q.x, ay - (bw + 1.5)), vec2(-1.75, 0.0), vec2(6.75, 1.35));
        float tBn = (q.x - 5.0) / 3.2;
        dBoost = min(dBoost, max(max(5.0 - q.x, q.x - 8.2), abs(ay - (bw + 1.5)) - 1.35 * (1.0 - tBn)));
        float tBe = clamp((-8.5 - q.x) / 1.5, 0.0, 1.0);
        dBoost = min(dBoost, max(max(-10.0 - q.x, q.x + 8.5), abs(ay - (bw + 1.5)) - (1.05 + 0.55 * tBe)));
    }

    float d = min(min(dB, dFin), min(dEng, dBoost));

    // 3) 上色（优先级：箭体 > 发动机 > 助推器 > 尾翼 > 黑描边）
    if (dB <= 0.0) {
        float wNow = q.x > 5.0 ? bw * (1.0 - (q.x - 5.0) / 8.5) : bw;
        bool shadow = q.y > wNow * 0.28;
        vec3 c = shadow ? vec3(0.60, 0.67, 0.78) : vec3(0.93, 0.95, 0.97);
        if (!shadow && q.y < -wNow * 0.30 && q.y > -wNow * 0.74 && q.x < 4.6) {
            c = vec3(1.0, 1.0, 1.0);
        }
        if (q.x > -5.4 && q.x < -3.2) {
            c = proto > 0.5
                    ? (shadow ? vec3(0.17, 0.30, 0.58) : vec3(0.27, 0.47, 0.86))
                    : (shadow ? vec3(0.56, 0.19, 0.16) : vec3(0.85, 0.30, 0.24));
        }
        if (q.x > 10.4) {
            c = proto > 0.5
                    ? (shadow ? vec3(0.16, 0.26, 0.50) : vec3(0.30, 0.50, 0.88))
                    : (shadow ? vec3(0.54, 0.20, 0.17) : vec3(0.84, 0.33, 0.26));
        }
        if (q.x > 0.0 && q.x < 2.8 && abs(q.y) < 1.0) {
            c = vec3(0.08, 0.17, 0.36);
            if (q.x < 1.2 && q.y < 0.2) c = vec3(0.50, 0.78, 0.98);
        }
        if (q.x > 2.9 && q.x < 3.25) c = vec3(0.22, 0.26, 0.34);
        if (q.x > -9.4 && q.x < -9.05) c = vec3(0.22, 0.26, 0.34);
        return vec4(c, 1.0);
    }
    if (dEng <= 0.0) {
        vec3 c = q.y > 0.0 ? vec3(0.22, 0.26, 0.34) : vec3(0.38, 0.44, 0.54);
        if (q.x < -11.2) c = q.y > 0.0 ? vec3(0.10, 0.12, 0.18) : vec3(0.20, 0.24, 0.32);
        return vec4(c, 1.0);
    }
    if (dBoost <= 0.0) {
        float ay = abs(q.y);
        bool shadow = q.y > 0.0;
        vec3 c;
        if (q.x < -8.6) {
            c = shadow ? vec3(0.20, 0.24, 0.32) : vec3(0.36, 0.42, 0.52);
        } else if (q.x > 5.0) {
            c = shadow ? vec3(0.16, 0.27, 0.52) : vec3(0.30, 0.50, 0.88);
        } else {
            c = shadow ? vec3(0.58, 0.65, 0.76) : vec3(0.91, 0.93, 0.96);
            if (!shadow && ay < bw + 1.5) c = vec3(1.0, 1.0, 1.0);
            if (q.x > -2.2 && q.x < -0.2) {
                c = shadow ? vec3(0.17, 0.30, 0.58) : vec3(0.27, 0.47, 0.86);
            }
        }
        return vec4(c, 1.0);
    }
    if (dFin <= 0.0) {
        bool shadow = q.y > 0.0;
        vec3 c = proto > 0.5
                ? (shadow ? vec3(0.16, 0.27, 0.52) : vec3(0.30, 0.50, 0.88))
                : (shadow ? vec3(0.52, 0.18, 0.15) : vec3(0.80, 0.29, 0.23));
        return vec4(c, 1.0);
    }
    if (d < 0.72) {
        return vec4(0.030, 0.034, 0.060, 1.0);
    }
    return outv;
}

void main() {
    vec2 block = floor(gl_FragCoord.xy / PixelSize);
    vec2 qfc = (block + 0.5) * PixelSize;
    vec2 uv = qfc / ScreenSize;
    vec2 ndc = uv * 2.0 - 1.0;
    vec4 vp = InvProj * vec4(ndc, 1.0, 1.0);
    vec3 vdir = normalize(vp.xyz / vp.w);
    vec3 D = normalize(CameraRight * vdir.x + CameraUp * vdir.y - CameraForward * vdir.z);
    vec3 L = normalize(vec3(D.z, D.y, D.x));
    float dith = bayer4(block);
    vec2 res = ScreenSize / PixelSize;

    // ── 1) 深空渐变（4 档硬带 + Bayer 抖动补缝）──────────────────────────
    vec3 col = vec3(0.010, 0.013, 0.032);
    float g = clamp(0.5 + 0.5 * L.y, 0.0, 1.0);
    float gb = floor(g * 4.0 + dith * 0.35 + 0.05) / 4.0;
    col = mix(vec3(0.006, 0.008, 0.024), vec3(0.026, 0.034, 0.076), gb);

    // 星云（稀疏硬边色块，细碎些避免大块平涂）
    float neb1 = hash21(floor(vec2(L.x * 11.0 + L.z * 5.0, L.y * 9.0 + L.z * 4.0)));
    col = mix(col, vec3(0.046, 0.028, 0.086), step(0.885, neb1 + dith * 0.04));
    float neb2 = hash21(floor(vec2(L.z * 12.0 - L.x * 6.0, L.y * 10.0 - L.x * 4.0)) + 19.0);
    col = mix(col, vec3(0.016, 0.052, 0.080), step(0.900, neb2 + dith * 0.04));

    // ── 2) 星野（细格子星点 + 3 档亮度硬点 + 2 态闪烁）─────────────────────
    float az = atan(L.x, L.z);
    float el = asin(clamp(L.y, -1.0, 1.0));
    vec2 sc = floor(vec2(az * max(cos(el), 0.12) * 115.0, el * 115.0));
    float sh = hash21(sc);
    if (sh > 0.9905) {
        float tw = hash11(sc.x * 13.7 + sc.y * 7.3 + floor(Time * 2.0 + sh * 9.0));
        float bright = sh > 0.9962 ? 1.0 : (sh > 0.9938 ? 0.72 : 0.42);
        if (tw > 0.16) {
            vec3 starCol = vec3(0.82, 0.88, 1.0);
            float tint = hash21(sc + 3.1);
            if (tint > 0.82) {
                starCol = vec3(1.0, 0.88, 0.72);
            } else if (tint < 0.12) {
                starCol = vec3(0.70, 0.86, 1.0);
            }
            if (bright > 0.99) {
                starCol = vec3(1.0, 1.0, 1.0);
            }
            col += starCol * bright * 0.92;
        }
    }

    // ── 3) 全部天体：实时 3D 赛璐璐球体（射线→球面法线→种子+坐标生物群系）──
    vec3 sunN = normalize(SunDir);
    // 太阳（自发光等离子球 + 三圈硬边日冕）
    drawBody(L, 0, sunN, SunAng, sunN, dith,
            vec3(1.0, 0.90, 0.58), vec3(1.0, 0.72, 0.30), vec3(0.52, 0.26, 0.11), col);
    // 水星（无大气）
    drawBody(L, 1, normalize(MerDir), MerAng, sunN, dith,
            vec3(0.0), vec3(0.0), vec3(0.0), col);
    // 金星（浓密云层 + 黄橙大气）
    drawBody(L, 2, normalize(VenDir), VenAng, sunN, dith,
            vec3(0.95, 0.76, 0.40), vec3(0.42, 0.30, 0.14), vec3(0.0), col);
    // 火星（稀薄大气）
    drawBody(L, 5, normalize(MarDir), MarAng, sunN, dith,
            vec3(0.86, 0.52, 0.38), vec3(0.34, 0.17, 0.12), vec3(0.0), col);
    // 谷神星（无大气）
    drawBody(L, 6, normalize(CerDir), CerAng, sunN, dith,
            vec3(0.0), vec3(0.0), vec3(0.0), col);
    // 月球（微弱光环）
    drawBody(L, 4, normalize(MoonDir), MoonAng, sunN, dith,
            vec3(0.10, 0.12, 0.20), vec3(0.045, 0.055, 0.10), vec3(0.0), col);
    // 地球（下视；最后画 = 离得最近，遮住背后的行星）
    drawEarth(L, sunN, dith, col);

    // ── 4) 前景三渲二火箭：默认关闭（ShowRocket=0）── 由实机软件光栅层 VoidRocketView 实时绘制
    //        仅在 Java 侧模型装配失败时回退为着色器手绘火箭（ShowRocket=1）
    if (ShowRocket > 0.5) {
        vec2 ctr = vec2(res.x * 0.64, res.y * 0.52);
        float u = res.y / 150.0;
        // P.y 向上为正（block.y 为 GL 的底起坐标），保证竖直发射时箭尖朝上
        vec2 P = vec2((block.x + 0.5 - ctr.x) / u, (block.y + 0.5 - ctr.y) / u);
        float tilt = radians(clamp(90.0 - PitchDeg, -82.0, 82.0));
        float cs = cos(tilt);
        float sn = sin(tilt);
        vec2 rq = vec2(P.x * sn + P.y * cs + 0.8, P.x * cs - P.y * sn);
        // 再入大气热障：箭体近似包围盒距离场 → 4 档硬边等离子鞘（白热→橙→品红→紫）+ 15Hz 硬边闪烁 + 尾迹拉长
        if (Plasma > 0.01) {
            vec2 cc = vec2(clamp(rq.x, -12.0, 13.5), clamp(rq.y, -2.5, 2.5));
            float pd = length(rq - cc);
            float tq = floor(Time * 15.0);
            float h = hash21(vec2(floor(rq.x * 3.0), floor(rq.y * 3.0)));
            float flick = 0.80 + 0.20 * fract(sin(tq * 12.9898 + h * 78.233) * 43758.5453);
            float tail = clamp((-rq.x - 6.0) / 14.0, 0.0, 1.0);
            float stream = 0.55 + 0.45 * sin(rq.x * 0.9 + Time * 17.0 + h * 12.0);
            float th = Plasma * (4.2 + 8.5 * tail * (0.45 + 0.55 * stream)) * flick * (0.85 + 0.30 * h);
            if (pd < th) {
                float rel = pd / th + dith * 0.14;
                vec3 pc;
                if (rel < 0.34) {
                    pc = vec3(1.0, 0.96, 0.82);
                } else if (rel < 0.66) {
                    pc = vec3(1.0, 0.59, 0.24);
                } else if (rel < 0.86) {
                    pc = vec3(0.88, 0.27, 0.43);
                } else {
                    pc = vec3(0.56, 0.17, 0.55);
                    if (h < 0.42) {
                        pc = col;
                    }
                }
                col = mix(col, pc, 0.90);
            }
        }
        vec4 ro = rocketOverlay(rq, Kind > 0.5 ? 1.0 : 0.0, Burning, Throttle, Time);
        if (ro.a > 0.5) {
            col = ro.rgb;
            if (Plasma > 0.01) {
                // 箭体前缘受热泛橙（保留箭体本身的三渲二色阶）
                float heatW = 0.42 * Plasma * clamp((rq.x + 4.0) / 17.5, 0.0, 1.0);
                col = mix(col, vec3(1.0, 0.86, 0.62), heatW);
            }
        }
    }

    fragColor = vec4(col, NsFade);
}
