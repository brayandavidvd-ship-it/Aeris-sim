package com.example.render

/**
 * Shaders GLSL ES 3.0 escritos a mano para Aeris Sim:
 * - Cielo Rayleigh/Mie con nubes escalonadas (básico, parallax, silver-lining) y tormenta gris realista.
 * - Terreno por biomas (altura + pendiente) con micro-detalle continuo (sin cuadros) y sombras 0/PCF4/2 cascadas.
 * - Agua Fresnel con oleaje, reflejo de cielo y especular solar.
 * - Bosques instanciados con desvanecimiento suave por distancia (sin línea de barrido).
 * - Aeronaves con PBR GGX ligero, líneas de panel procedurales y cristal de cabina reflectante.
 * - Postproceso ACES + bloom contenido en luces/PAPI/postcombustión, viñeta, lluvia y lens flare.
 */
object GlShaders {

    // ---------- 1. CIELO ATMOSFÉRICO RAYLEIGH/MIE + SOL, LUNA, ESTRELLAS, NUBES ----------
    const val SKY_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
uniform mat4 uViewProjNoTrans;
out vec3 vDir;
void main() {
    vDir = aPos;
    vec4 pos = uViewProjNoTrans * vec4(aPos, 1.0);
    gl_Position = pos.xyww;
}
"""

    const val SKY_FRAG = """#version 300 es
precision highp float;
in vec3 vDir;
uniform vec3 uSunDir;
uniform float uTime;
uniform float uCloudCoverage;
uniform float uStormFactor;
uniform float uLightning;
uniform float uCloudQuality; // 0=básico, 1=medio, 2=alto parallax, 3=ultra silver-lining
out vec4 fragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float noise2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm(vec2 p, int oct) {
    float v = 0.0;
    float a = 0.5;
    mat2 rot = mat2(0.8, 0.6, -0.6, 0.8);
    for (int i = 0; i < 5; i++) {
        if (i >= oct) break;
        v += a * noise2(p);
        p = rot * p * 2.04;
        a *= 0.5;
    }
    return v;
}

void main() {
    vec3 dir = normalize(vDir);
    vec3 sunDir = normalize(uSunDir);
    float sunEl = sunDir.y;

    float dayFactor = smoothstep(-0.18, 0.25, sunEl);
    float sunsetFactor = exp(-pow(abs(sunEl - 0.05) * 4.2, 2.0)) * (1.0 - uStormFactor * 0.8);

    // Dispersión Rayleigh/Mie
    vec3 zenithDay = mix(vec3(0.09, 0.30, 0.68), vec3(0.14, 0.20, 0.27), uStormFactor);
    vec3 horizonDay = mix(vec3(0.54, 0.72, 0.90), vec3(0.24, 0.30, 0.37), uStormFactor);
    vec3 zenithNight = vec3(0.015, 0.025, 0.055);
    vec3 horizonNight = vec3(0.035, 0.055, 0.10);
    vec3 sunsetCol = vec3(0.96, 0.45, 0.20);

    float h = clamp(dir.y, 0.0, 1.0);
    float rayleighCurve = pow(1.0 - h, 2.35);

    vec3 zenith = mix(zenithNight, zenithDay, dayFactor);
    vec3 horizon = mix(horizonNight, horizonDay, dayFactor);
    vec3 sky = mix(zenith, horizon, rayleighCurve);

    float sunAlign = max(dot(dir, sunDir), 0.0);
    sky += sunsetCol * sunsetFactor * pow(1.0 - h, 2.0) * (0.28 + 0.72 * pow(sunAlign, 2.0));

    // Halo Mie y disco solar atenuados en tormenta
    float clearSky = 1.0 - uStormFactor * 0.88;
    float mie = pow(sunAlign, 18.0) * 0.35 + pow(sunAlign, 190.0) * 1.1;
    vec3 sunCol = mix(vec3(1.0, 0.55, 0.28), vec3(1.0, 0.96, 0.88), smoothstep(-0.02, 0.35, sunEl));
    sky += sunCol * mie * smoothstep(-0.15, 0.08, sunEl) * clearSky;
    float sunDisk = smoothstep(0.9986, 0.9995, sunAlign);
    sky += sunCol * sunDisk * 3.6 * smoothstep(-0.08, 0.05, sunEl) * clearSky;

    // Luna y estrellas de noche
    float nightFactor = 1.0 - dayFactor;
    if (nightFactor > 0.02 && dir.y > 0.0) {
        vec3 moonDir = -sunDir;
        float moonAlign = max(dot(dir, moonDir), 0.0);
        float moonDisk = smoothstep(0.9982, 0.9990, moonAlign);
        float moonGlow = pow(moonAlign, 38.0) * 0.22;
        sky += vec3(0.76, 0.85, 1.0) * (moonDisk * 1.5 + moonGlow) * nightFactor * clearSky;

        // Estrellas circulares suaves y pequeñas con brillo variable (sin cuadros pixelados)
        vec2 starGrid = dir.xz / (dir.y + 0.30) * 68.0;
        vec2 cell = floor(starGrid);
        vec2 f = fract(starGrid) - 0.5;
        float starSeed = hash21(cell);
        if (starSeed > 0.962) {
            vec2 jitter = (vec2(hash21(cell + 17.3), hash21(cell + 43.1)) - 0.5) * 0.62;
            float d = length(f - jitter);
            float radius = mix(0.055, 0.115, hash21(cell + 9.7));
            float disc = smoothstep(radius, radius * 0.18, d);
            float mag = mix(0.28, 1.0, pow(hash21(cell + 29.4), 2.0));
            float twinkle = 0.72 + 0.28 * sin(uTime * (1.8 + starSeed * 3.0) + starSeed * 120.0);
            float vis = nightFactor * smoothstep(0.04, 0.30, dir.y) * (1.0 - uCloudCoverage * 0.85);
            vec3 starCol = mix(vec3(0.82, 0.89, 1.0), vec3(1.0, 0.94, 0.86), hash21(cell + 61.2));
            sky += starCol * disc * mag * twinkle * vis;
        }
    }

    // Nubes multicapa con detalle escalonado según nivel gráfico
    if (dir.y > 0.02) {
        int oct = (uCloudQuality >= 2.5) ? 5 : ((uCloudQuality >= 1.5) ? 4 : 3);
        vec2 uvBase = dir.xz / (dir.y + 0.14) * 1.55 + vec2(uTime * 0.011, uTime * 0.005);
        float c1 = fbm(uvBase, oct);
        float c2 = (uCloudQuality >= 1.5) ? fbm(uvBase * 2.25 - vec2(uTime * 0.007, 0.0), 3) : c1;
        float shape = c1 * 0.72 + c2 * 0.28;
        float density = smoothstep(1.0 - uCloudCoverage - 0.14, 1.0 - uCloudCoverage + 0.30, shape);

        // Segunda capa alta en Alto y Ultra (parallax)
        if (uCloudQuality >= 1.5) {
            vec2 uvHigh = dir.xz / (dir.y + 0.32) * 2.35 + vec2(uTime * 0.006, -uTime * 0.004);
            float highC = fbm(uvHigh, 3);
            density = max(density, smoothstep(1.0 - uCloudCoverage - 0.04, 1.0 - uCloudCoverage + 0.38, highC) * 0.45);
        }
        density *= smoothstep(0.02, 0.22, dir.y);

        float lit = 0.52 + 0.48 * smoothstep(-0.2, 0.8, (fbm(uvBase + sunDir.xz * 0.17, 2) - c1) * 3.0 + 0.35);
        // Base de nube realista: blanca cálida en día, pizarra oscura en tormenta
        vec3 cloudLit = mix(vec3(0.08, 0.10, 0.15), mix(vec3(0.95, 0.96, 0.98), vec3(0.32, 0.36, 0.42), uStormFactor), dayFactor);
        vec3 cloudDark = mix(vec3(0.04, 0.06, 0.09), mix(vec3(0.50, 0.59, 0.69), vec3(0.11, 0.14, 0.19), uStormFactor), dayFactor);
        vec3 cloudCol = mix(cloudDark, cloudLit, lit);
        cloudCol += sunsetCol * sunsetFactor * 0.48;

        // Silver lining en bordes de nube (Ultra)
        if (uCloudQuality >= 2.5) {
            float rim = (1.0 - density * 0.65) * pow(sunAlign, 6.0) * dayFactor * (1.0 - uStormFactor * 0.7);
            cloudCol += sunCol * rim * 0.42;
        }
        cloudCol += vec3(0.62, 0.72, 0.88) * uLightning * 1.15;

        sky = mix(sky, cloudCol, density * mix(0.86, 0.96, uStormFactor));
    }

    if (dir.y < 0.0) {
        sky = mix(horizon, horizon * 0.40, clamp(-dir.y * 4.0, 0.0, 1.0));
    }
    sky += vec3(0.42, 0.54, 0.75) * uLightning * 0.25;

    fragColor = vec4(sky, 1.0);
}
"""

    // ---------- 2. TERRENO POR CHUNKS CON MICRO-DETALLE SUAVE, BIOMAS Y 0/1/2 CASCADAS SOMBRA ----------
    const val TERRAIN_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
uniform mat4 uViewProj;
uniform mat4 uLightSpaceMatrix;
uniform mat4 uLightSpaceMatrixFar;
out vec3 vWorldPos;
out vec3 vNormal;
out vec4 vLightPos;
out vec4 vLightPosFar;
void main() {
    vWorldPos = aPos;
    vNormal = aNormal;
    vLightPos = uLightSpaceMatrix * vec4(aPos, 1.0);
    vLightPosFar = uLightSpaceMatrixFar * vec4(aPos, 1.0);
    gl_Position = uViewProj * vec4(aPos, 1.0);
}
"""

    const val TERRAIN_FRAG = """#version 300 es
precision highp float;
in vec3 vWorldPos;
in vec3 vNormal;
in vec4 vLightPos;
in vec4 vLightPosFar;

uniform vec3 uSunDir;
uniform vec3 uCamPos;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform float uDayFactor;
uniform float uStormFactor;
uniform float uLightning;
uniform float uShadowMode; // 0=off, 1=simple blob, 2=PCF4, 3=2-cascade PCF4
uniform float uUltraDetail; // 0=estándar, 1=Ultra 3 octavas micro-ruido + parcelas + caminos
uniform float uDualScaleTex; // 0=1 escala (Bajo), 1=doble escala anti-tiling (Medio/Alto/Ultra)
uniform sampler2D uShadowMap;
uniform sampler2D uShadowMapFar;
uniform sampler2D uTexGrass;
uniform sampler2D uTexRock;
uniform sampler2D uTexSnow;

out vec4 fragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(127.1, 311.7));
    p += dot(p, p + 34.23);
    return fract(p.x * p.y);
}

// Ruido de valor continuo (bilineal smoothstep) para evitar cualquier cuadro plano
float smoothNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float pcf4(sampler2D smap, vec4 lp, vec3 n, vec3 l) {
    vec3 proj = lp.xyz / lp.w * 0.5 + 0.5;
    if (proj.x < 0.0 || proj.x > 1.0 || proj.y < 0.0 || proj.y > 1.0 || proj.z > 1.0) return -1.0;
    float bias = max(0.0022 * (1.0 - dot(n, l)), 0.0007);
    vec2 texel = vec2(1.0 / 1024.0);
    float s = 0.0;
    s += (proj.z - bias > texture(smap, proj.xy + vec2(-0.5, -0.5) * texel).r) ? 1.0 : 0.0;
    s += (proj.z - bias > texture(smap, proj.xy + vec2( 0.5, -0.5) * texel).r) ? 1.0 : 0.0;
    s += (proj.z - bias > texture(smap, proj.xy + vec2(-0.5,  0.5) * texel).r) ? 1.0 : 0.0;
    s += (proj.z - bias > texture(smap, proj.xy + vec2( 0.5,  0.5) * texel).r) ? 1.0 : 0.0;
    return s * 0.25 * 0.58;
}

float calcShadow(vec4 lpNear, vec4 lpFar, vec3 n, vec3 l) {
    if (uShadowMode < 1.5) return 0.0;
    float nearS = pcf4(uShadowMap, lpNear, n, l);
    if (nearS >= 0.0) return nearS;
    if (uShadowMode >= 2.5) {
        float farS = pcf4(uShadowMapFar, lpFar, n, l);
        if (farS >= 0.0) return farS * 0.85;
    }
    return 0.0;
}

vec3 sampleDualScale(sampler2D tex, vec2 worldXZ, float nearMeters, float farMeters, float farMix) {
    vec2 uvNear = mod(worldXZ, nearMeters * 16.0) / nearMeters;
    vec3 texNear = texture(tex, uvNear).rgb;
    if (uDualScaleTex < 0.5) return texNear;
    // Rotación 0.43 rad (cos=0.90896575, sin=0.41687080) antes de mod para evitar costuras
    vec2 rotXZ = mat2(0.90896575, -0.41687080, 0.41687080, 0.90896575) * worldXZ;
    vec2 uvFar = mod(rotXZ, farMeters * 16.0) / farMeters;
    vec3 texFar = texture(tex, uvFar).rgb;
    return mix(texNear, texFar, farMix);
}

vec3 sampleRockTriplanar(vec3 worldPos, vec3 n) {
    vec3 topTex = sampleDualScale(uTexRock, worldPos.xz, 22.0, 110.0, 0.30);
    if (n.y > 0.80) return topTex;
    vec3 w = abs(n);
    w = w * w * w;
    w /= max(w.x + w.y + w.z, 0.0001);
    vec3 xTex = texture(uTexRock, mod(worldPos.zy, 352.0) / 22.0).rgb;
    vec3 zTex = texture(uTexRock, mod(worldPos.xy, 352.0) / 22.0).rgb;
    return xTex * w.x + topTex * w.y + zTex * w.z;
}

void main() {
    vec3 n = normalize(vNormal);
    vec3 l = normalize(uSunDir);
    float h = vWorldPos.y;
    float slope = 1.0 - clamp(n.y, 0.0, 1.0);
    float dist = length(vWorldPos - uCamPos);
    // Desvanecer influencia de textura: ~900 m en Bajo, ~1600 m en Medio/Alto/Ultra
    float fadeStart = (uDualScaleTex > 0.5) ? 1400.0 : 820.0;
    float fadeEnd = (uDualScaleTex > 0.5) ? 2100.0 : 1450.0;
    float texFade = 1.0 - smoothstep(fadeStart, fadeEnd, dist);

    // Ruido continuo multifrecuencia (elimina cuadros visibles en el suelo)
    float nMacro = smoothNoise(vWorldPos.xz * 0.007);
    float nMid = smoothNoise(vWorldPos.xz * 0.045 + vec2(3.7, -1.9));
    float nFine = smoothNoise(vWorldPos.xz * 0.24 + vec2(-8.2, 5.1));
    float micro = (nMacro * 0.45 + nMid * 0.35 + nFine * 0.20);

    // Paleta de biomas con alto contraste natural (presente desde Bajo/Medio)
    vec3 sand = mix(vec3(0.68, 0.58, 0.41), vec3(0.79, 0.70, 0.52), micro);
    vec3 valleyGrass = mix(vec3(0.13, 0.29, 0.13), vec3(0.24, 0.43, 0.20), nMacro * 0.65 + nFine * 0.35);
    vec3 deepForest = mix(vec3(0.08, 0.19, 0.10), vec3(0.15, 0.30, 0.14), nMid);
    vec3 rockBrown = vec3(0.35, 0.29, 0.24);
    vec3 rockGrey = vec3(0.34, 0.36, 0.39);
    float strata = sin(h * 0.16 + nMid * 3.5) * 0.5 + 0.5;
    vec3 rock = mix(rockBrown, rockGrey, strata * 0.7 + nFine * 0.3) * (0.85 + micro * 0.28);
    vec3 snow = mix(vec3(0.82, 0.86, 0.90), vec3(0.92, 0.95, 0.98), micro);

    // Mezcla por altura Y pendiente (normal.y)
    float grassMask = smoothstep(1.5, 12.0 + nMacro * 8.0, h);
    float forestMask = smoothstep(55.0, 145.0, h + nMacro * 35.0);
    float rockMask = clamp(smoothstep(0.18, 0.44, slope) + smoothstep(225.0, 340.0, h + nMacro * 40.0), 0.0, 1.0);
    float snowMask = smoothstep(300.0, 425.0, h - slope * 135.0 + nMid * 28.0);
    float mesaFactor = smoothstep(10500.0, 15500.0, vWorldPos.x);

    // Muestreo de texturas CC0 reales (con fade extendido y triplanar en laderas empinadas)
    if (texFade > 0.01) {
        if (grassMask > 0.01 && snowMask < 0.99) {
            vec3 grassTex = sampleDualScale(uTexGrass, vWorldPos.xz, 18.0, 95.0, 0.30);
            valleyGrass = mix(valleyGrass, grassTex * 1.15, 0.72 * texFade);
            deepForest = mix(deepForest, grassTex * vec3(0.76, 0.88, 0.74), 0.58 * texFade);
        }
        if (rockMask > 0.01 || n.y < 0.80 || mesaFactor > 0.01) {
            vec3 rockTex = sampleRockTriplanar(vWorldPos, n);
            vec3 rockDetail = pow(max(rockTex, vec3(0.0001)), vec3(1.05)) * 1.08;
            rock = mix(rock, rockDetail, 0.78 * texFade);
        }
        if (snowMask > 0.01) {
            vec3 snowTex = sampleDualScale(uTexSnow, vWorldPos.xz, 24.0, 115.0, 0.30);
            // Suaviza las vetas oscuras de terrain_snow.jpg para mantener picos blancos limpios
            vec3 cleanSnow = mix(vec3(0.92, 0.94, 0.97), snowTex * vec3(1.06, 1.07, 1.09), 0.38);
            snow = mix(snow, cleanSnow, 0.82 * texFade);
        }
    }

    vec3 albedo = sand;
    albedo = mix(albedo, valleyGrass, grassMask);
    albedo = mix(albedo, deepForest, forestMask);
    albedo = mix(albedo, rock, rockMask);
    albedo = mix(albedo, snow, snowMask);

    // Bioma árido de cañón y meseta roja en el sector Este (Meseta Este / SSME)
    if (mesaFactor > 0.01) {
        vec3 redSand = mix(vec3(0.70, 0.48, 0.32), vec3(0.79, 0.58, 0.40), micro);
        vec3 canyonWall = mix(vec3(0.50, 0.27, 0.19), vec3(0.64, 0.38, 0.25), strata * 0.7 + nFine * 0.3);
        if (texFade > 0.01) {
            vec3 rockTex = sampleRockTriplanar(vWorldPos, n);
            vec3 rockDetail = pow(max(rockTex, vec3(0.0001)), vec3(1.05)) * 1.08;
            canyonWall = mix(canyonWall, canyonWall * (0.62 + 0.88 * rockDetail), 0.68 * texFade);
        }
        vec3 mesaCol = mix(redSand, canyonWall, clamp(smoothstep(0.14, 0.38, slope) + strata * 0.22, 0.0, 1.0));
        albedo = mix(albedo, mesaCol, mesaFactor * (1.0 - snowMask * 0.65));
    }

    // Detalle extra de 3 octavas exclusivo de modo Ultra (arena húmeda, roca estriada, nieve cristalina y parcelas agrícolas)
    if (uUltraDetail > 0.5) {
        float u1 = smoothNoise(vWorldPos.xz * 0.14 + vec2(11.3, -4.7));
        float u2 = smoothNoise(vWorldPos.xz * 0.42 + vec2(-6.1, 13.8));
        float u3 = smoothNoise(vWorldPos.xz * 1.15 + vec2(2.4, 9.2));
        float ultraMicro = (u1 * 0.50 + u2 * 0.32 + u3 * 0.18) - 0.5;
        albedo *= (1.0 + ultraMicro * 0.24);
        // Arena húmeda junto al nivel del mar
        float wetSand = (1.0 - smoothstep(0.0, 2.6, h)) * (1.0 - rockMask);
        albedo = mix(albedo, albedo * vec3(0.70, 0.72, 0.76), wetSand * 0.75);
        // Cristales sutiles en nieve
        if (snowMask > 0.25) {
            float sparkle = smoothstep(0.84, 0.99, u3) * 0.12 * snowMask;
            albedo += vec3(sparkle);
        }
        // Parcelas agrícolas rotadas en valles llanos (baja pendiente, entre 8 y 85 m)
        float valleyMask = smoothstep(8.0, 24.0, h) * (1.0 - smoothstep(68.0, 125.0, h)) * (1.0 - smoothstep(0.04, 0.14, slope)) * (1.0 - mesaFactor);
        if (valleyMask > 0.02) {
            vec2 ruv = mat2(0.86, -0.50, 0.50, 0.86) * (vWorldPos.xz * 0.0022);
            vec2 cell = floor(ruv);
            vec2 f = fract(ruv);
            float patchId = hash21(cell);
            float edge = smoothstep(0.03, 0.06, min(min(f.x, 1.0 - f.x), min(f.y, 1.0 - f.y)));
            vec3 cropGold = vec3(0.56, 0.49, 0.24);
            vec3 cropDark = vec3(0.14, 0.31, 0.12);
            vec3 cropWarm = vec3(0.36, 0.42, 0.19);
            vec3 cropCol = (patchId < 0.33) ? cropGold : ((patchId < 0.68) ? cropDark : cropWarm);
            // Surcos suaves
            cropCol *= 0.92 + 0.08 * sin(f.x * 52.0);
            float patchArea = smoothstep(0.42, 0.68, nMacro);
            albedo = mix(albedo, cropCol, valleyMask * patchArea * edge * 0.52);
        }
    }

    // Iluminación direccional + sombreado hemisférico azulado (evita aspecto plano)
    float ndl = max(dot(n, l), 0.0);
    float shadow = calcShadow(vLightPos, vLightPosFar, n, l);
    float stormDim = mix(1.0, 0.52, uStormFactor);
    vec3 sunCol = mix(vec3(1.0, 0.55, 0.28), vec3(1.0, 0.96, 0.88), smoothstep(-0.02, 0.35, l.y)) * stormDim;
    vec3 ambientSky = mix(vec3(0.05, 0.08, 0.14), mix(vec3(0.32, 0.46, 0.64), vec3(0.20, 0.25, 0.31), uStormFactor), uDayFactor);
    vec3 ambientGround = mix(vec3(0.03, 0.04, 0.05), vec3(0.14, 0.16, 0.13), uDayFactor) * mix(1.0, 0.72, uStormFactor);
    vec3 ambient = mix(ambientGround, ambientSky, n.y * 0.5 + 0.5);

    // Pequeña oclusión ambiental aproximada en laderas inclinadas
    float ao = mix(0.76, 1.0, n.y);
    vec3 color = albedo * (ambient * 0.76 * ao + sunCol * ndl * (1.0 - shadow) * (0.14 + 1.12 * uDayFactor));
    color += albedo * vec3(0.45, 0.58, 0.82) * uLightning * 0.38;

    // Niebla aérea exponencial (en tormenta se mantiene azul-gris y deja visible la pista cercana)
    float fogAmt = 1.0 - exp(-pow(dist * uFogDensity, 1.48));
    color = mix(color, uFogColor, clamp(fogAmt, 0.0, 0.92));

    fragColor = vec4(color, 1.0);
}
"""

    // ---------- 3. AGUA CON FRESNEL, OLAS Y REFLEJO SOLAR ----------
    const val WATER_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
uniform mat4 uViewProj;
uniform vec2 uOffsetXZ;
uniform float uTime;
uniform float uWaterQuality; // 0=básico, 1=olas, 2=especular, 3=ultra
out vec3 vWorldPos;
void main() {
    vec3 wp = aPos + vec3(uOffsetXZ.x, 0.0, uOffsetXZ.y);
    if (uWaterQuality >= 0.5) {
        float w1 = sin(wp.x * 0.035 + uTime * 1.4) * 0.28;
        float w2 = cos(wp.z * 0.045 - uTime * 1.1) * 0.22;
        wp.y = w1 + w2;
    }
    vWorldPos = wp;
    gl_Position = uViewProj * vec4(wp, 1.0);
}
"""

    const val WATER_FRAG = """#version 300 es
precision highp float;
in vec3 vWorldPos;
uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform float uDayFactor;
uniform float uStormFactor;
uniform float uTime;
uniform float uLightning;
uniform float uWaterQuality;

out vec4 fragColor;

void main() {
    vec2 p = vWorldPos.xz;
    float dist = length(vWorldPos - uCamPos);
    // Atenuación progresiva por distancia para eliminar anillos concéntricos / moiré al atardecer
    float waveFade = 1.0 - smoothstep(140.0, 2100.0, dist);
    float fineFade = 1.0 - smoothstep(60.0, 680.0, dist);

    vec3 n = vec3(0.0, 1.0, 0.0);
    if (uWaterQuality >= 0.5 && waveFade > 0.005) {
        float amp = mix(0.038, 0.072, clamp(uWaterQuality / 3.0, 0.0, 1.0)) * waveFade;
        float fineAmp = amp * 0.45 * fineFade;
        float nx = cos(p.x * 0.055 + uTime * 1.35) * amp + cos(p.x * 0.17 + p.y * 0.11 + uTime * 2.0) * fineAmp;
        float nz = sin(p.y * 0.062 - uTime * 1.15) * amp + sin(p.y * 0.18 - p.x * 0.10 + uTime * 1.8) * fineAmp;
        n = normalize(vec3(nx, 1.0, nz));
    }

    vec3 viewDir = normalize(uCamPos - vWorldPos);
    vec3 sunDir = normalize(uSunDir);
    vec3 refl = reflect(-viewDir, n);

    float cosTheta = max(dot(n, viewDir), 0.0);
    float fresnel = 0.04 + 0.96 * pow(1.0 - cosTheta, 4.0);

    vec3 skyZenith = mix(vec3(0.02, 0.04, 0.08), mix(vec3(0.10, 0.34, 0.72), vec3(0.15, 0.20, 0.26), uStormFactor), uDayFactor);
    vec3 skyHoriz = mix(vec3(0.04, 0.07, 0.13), mix(vec3(0.56, 0.74, 0.92), vec3(0.24, 0.30, 0.37), uStormFactor), uDayFactor);
    vec3 skyRefl = mix(skyHoriz, skyZenith, clamp(refl.y, 0.0, 1.0));

    vec3 deepWater = mix(vec3(0.01, 0.03, 0.06), mix(vec3(0.02, 0.14, 0.26), vec3(0.05, 0.10, 0.15), uStormFactor), uDayFactor);
    vec3 shallowWater = mix(vec3(0.02, 0.06, 0.10), mix(vec3(0.07, 0.43, 0.48), vec3(0.10, 0.20, 0.24), uStormFactor), uDayFactor);
    float shoreFactor = smoothstep(-3200.0, -350.0, vWorldPos.x);
    // Lago Esmeralda (zona NW) recibe tono turquesa más claro
    float lakeMask = 1.0 - smoothstep(1800.0, 4200.0, length(vWorldPos.xz - vec2(-13450.0, -16350.0)));
    vec3 waterCol = mix(deepWater, shallowWater, clamp(shoreFactor * 0.65 + lakeMask * 0.75, 0.0, 1.0));
    // Espuma sutil de orilla animada (atenuada lejos para evitar aliasing)
    float foamNoise = sin(p.x * 0.11 + uTime * 1.5) * cos(p.y * 0.12 - uTime * 1.1);
    float foamBand = fineFade * smoothstep(0.68, 0.94, foamNoise) * (smoothstep(-900.0, -240.0, vWorldPos.x) * 0.16 + lakeMask * 0.14) * (0.35 + 0.65 * uDayFactor);
    waterCol = mix(waterCol, vec3(0.86, 0.92, 0.95), foamBand);

    float reflStrength = (uWaterQuality >= 2.5) ? 0.90 : 0.76;
    vec3 col = mix(waterCol, skyRefl, fresnel * reflStrength);

    // Especular solar suave en Alto y Ultra (se ensancha con la distancia para evitar moiré al atardecer)
    if (uWaterQuality >= 1.5) {
        vec3 halfVec = normalize(sunDir + viewDir);
        float maxSpecPow = (uWaterQuality >= 2.5) ? 220.0 : 140.0;
        float specPow = mix(42.0, maxSpecPow, waveFade);
        float specFade = mix(0.32, 1.0, waveFade);
        float spec = pow(max(dot(n, halfVec), 0.0), specPow) * specFade;
        vec3 sunCol = mix(vec3(1.0, 0.58, 0.28), vec3(1.0, 0.97, 0.88), smoothstep(-0.02, 0.35, sunDir.y));
        col += sunCol * spec * (0.18 + 1.35 * uDayFactor) * (1.0 - uStormFactor * 0.85);
    }
    col += vec3(0.45, 0.58, 0.82) * uLightning * 0.30;

    float fogAmt = 1.0 - exp(-pow(dist * uFogDensity, 1.48));
    col = mix(col, uFogColor, clamp(fogAmt, 0.0, 0.92));

    fragColor = vec4(col, 0.94);
}
"""

    // ---------- 4. BOSQUES INSTANCIADOS CON FADE SUAVE POR DISTANCIA (SIN LÍNEA DE BARRIDO) ----------
    const val TREE_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec4 aInstancePosScale; // xyz = pos, w = scale
uniform mat4 uViewProj;
uniform vec3 uCamPos;
uniform float uTreeMaxDist;
uniform float uTime;
out vec3 vNormal;
out vec3 vWorldPos;
out float vTint;
out float vFade;
void main() {
    float dist = length(aInstancePosScale.xz - uCamPos.xz);
    // Escalado suave en el último 15% del radio: cero aparición o desaparición brusca
    float fade = smoothstep(uTreeMaxDist, uTreeMaxDist * 0.85, dist);
    float s = aInstancePosScale.w * fade;
    vec3 wp = vec3(aPos.x * s, aPos.y * s, aPos.z * s) + aInstancePosScale.xyz;
    float sway = sin(uTime * 1.35 + aInstancePosScale.x * 0.07 + aInstancePosScale.z * 0.07) * 0.32 * fade;
    wp.x += sway * (aPos.y / 14.0);
    vWorldPos = wp;
    vNormal = aNormal;
    vTint = fract(sin(dot(aInstancePosScale.xz, vec2(12.9898, 78.233))) * 43758.5453);
    vFade = fade;
    gl_Position = uViewProj * vec4(wp, 1.0);
}
"""

    const val TREE_FRAG = """#version 300 es
precision highp float;
in vec3 vNormal;
in vec3 vWorldPos;
in float vTint;
in float vFade;
uniform vec3 uSunDir;
uniform vec3 uCamPos;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform float uDayFactor;
uniform float uStormFactor;
out vec4 fragColor;
void main() {
    if (vFade < 0.04) discard;
    vec3 n = normalize(vNormal);
    vec3 l = normalize(uSunDir);
    float ndl = max(dot(n, l), 0.0);
    vec3 base = mix(vec3(0.07, 0.21, 0.10), vec3(0.15, 0.33, 0.15), vTint);
    float stormDim = mix(1.0, 0.56, uStormFactor);
    vec3 col = base * (mix(0.12, 0.42, uDayFactor) * stormDim + ndl * (0.18 + 0.88 * uDayFactor) * stormDim);
    float dist = length(vWorldPos - uCamPos);
    float fogAmt = 1.0 - exp(-pow(dist * uFogDensity, 1.48));
    col = mix(col, uFogColor, clamp(fogAmt, 0.0, 0.92));
    fragColor = vec4(col, 1.0);
}
"""

    // ---------- 5. AERONAVES PBR GGX + LÍNEAS DE PANEL, PISTAS, TORRES, LUCES Y AROS ----------
    const val LIT_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
uniform mat4 uModel;
uniform mat4 uViewProj;
uniform mat4 uLightSpaceMatrix;
uniform mat4 uLightSpaceMatrixFar;
out vec3 vLocalPos;
out vec3 vWorldPos;
out vec3 vNormal;
out float vMatCode;
out vec4 vLightPos;
out vec4 vLightPosFar;
void main() {
    vLocalPos = aPos;
    vec4 wp = uModel * vec4(aPos, 1.0);
    vWorldPos = wp.xyz;
    float nLen = length(aNormal);
    vMatCode = nLen;
    vec3 unitN = aNormal / max(nLen, 0.0001);
    vNormal = normalize(mat3(uModel) * unitN);
    vLightPos = uLightSpaceMatrix * wp;
    vLightPosFar = uLightSpaceMatrixFar * wp;
    gl_Position = uViewProj * wp;
}
"""

    const val LIT_FRAG = """#version 300 es
precision highp float;
in vec3 vLocalPos;
in vec3 vWorldPos;
in vec3 vNormal;
in float vMatCode;
in vec4 vLightPos;
in vec4 vLightPosFar;

uniform vec4 uColor;
uniform float uMetallic;
uniform float uRoughness;
uniform float uMaterialKind; // 0=normal, 1=fusalaje aluminio+paneles, 2=cristal cabina, 3=goma mate, 4=concreto hangar, 5=paredes hangar, 6=asfalto pista
uniform float uHangarLightBoost;
uniform float uUseSurfaceTex; // 0=procedural puro, 1=modular con uSurfaceTex
uniform vec3 uTexScale; // escala física local en metros (p. ej. pista width/length)
uniform vec3 uEmissive;
uniform vec3 uSunDir;
uniform vec3 uCamPos;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform float uDayFactor;
uniform float uStormFactor;
uniform float uShadowMode;
uniform sampler2D uShadowMap;
uniform sampler2D uShadowMapFar;
uniform sampler2D uSurfaceTex;

out vec4 fragColor;

float ggxDist(float ndh, float rough) {
    float a = rough * rough;
    float a2 = a * a;
    float denom = ndh * ndh * (a2 - 1.0) + 1.0;
    return a2 / max(3.14159 * denom * denom, 0.0001);
}

void main() {
    vec3 n = normalize(vNormal);
    vec3 l = normalize(uSunDir);
    vec3 v = normalize(uCamPos - vWorldPos);
    vec3 h = normalize(l + v);

    float ndl = max(dot(n, l), 0.0);
    float ndv = max(dot(n, v), 0.0);
    float ndh = max(dot(n, h), 0.0);
    float hdv = max(dot(h, v), 0.0);

    vec3 baseCol = uColor.rgb;
    float rough = clamp(uRoughness, 0.08, 0.96);
    float metal = clamp(uMetallic, 0.0, 1.0);
    float specScale = 1.0;

    // Líneas de panel anti-aliasing (fwidth + smoothstep) + micro-grano metálico opcional en aeronaves
    if (uMaterialKind > 0.5 && uMaterialKind < 1.5) {
        vec2 pUV = vLocalPos.xz * 1.15;
        vec2 fwA = fwidth(pUV);
        vec2 gridA = abs(fract(pUV) - 0.5);
        float dA = 0.5 - max(gridA.x, gridA.y);
        float aaA = max(0.015, max(fwA.x, fwA.y) * 1.35);
        float seamA = smoothstep(0.0, aaA, dA);

        vec2 pUV2 = vLocalPos.yz * 1.45;
        vec2 fwB = fwidth(pUV2);
        vec2 gridB = abs(fract(pUV2) - 0.5);
        float dB = 0.5 - max(gridB.x, gridB.y);
        float aaB = max(0.015, max(fwB.x, fwB.y) * 1.35);
        float seamB = smoothstep(0.0, aaB, dB);

        float panelSeam = min(seamA, seamB);
        float panelTone = fract(sin(dot(floor(pUV), vec2(12.9898, 78.233))) * 43758.5453);
        baseCol *= mix(0.84, 1.03, panelSeam) * (0.97 + 0.05 * panelTone);
        rough = clamp(rough + (1.0 - panelSeam) * 0.14, 0.14, 0.85);

        // aircraft_metal.jpg es oscura: se usa solo como modulación sutil de brillo y rugosidad
        if (uUseSurfaceTex > 0.5) {
            vec2 metalUV = (abs(n.y) > 0.55) ? (vLocalPos.xz / 2.6) : ((abs(n.x) > 0.55) ? (vLocalPos.zy / 2.6) : (vLocalPos.xy / 2.6));
            vec3 metalTex = texture(uSurfaceTex, metalUV).rgb;
            float metalGrain = dot(metalTex, vec3(0.299, 0.587, 0.114));
            baseCol *= mix(0.88, 1.08, metalGrain);
            specScale = mix(0.65, 1.35, metalGrain);
            rough = clamp(rough + (0.5 - metalGrain) * 0.10, 0.12, 0.85);
        }
    } else if (uMaterialKind > 5.5 && uMaterialKind < 6.5) {
        // Asfalto real en pistas y rodajes (~11 m por repetición en coordenadas locales)
        if (uUseSurfaceTex > 0.5) {
            vec2 rwUV = (vLocalPos.xz * uTexScale.xz) / 11.0;
            vec3 aspTex = texture(uSurfaceTex, rwUV).rgb;
            float aspLuma = dot(aspTex, vec3(0.299, 0.587, 0.114));
            vec3 aspAlbedo = mix(baseCol * 1.08, aspTex * 0.96, 0.82) * mix(0.88, 1.08, aspLuma);
            baseCol = mix(baseCol, aspAlbedo, 0.92);
            rough = clamp(0.76 + (0.5 - aspLuma) * 0.16, 0.62, 0.94);
        }
    } else if (uMaterialKind > 4.5 && uMaterialKind < 5.5) {
        // Lámina acanalada metálica + textura hangar_walls.jpg con tinte gris azulado claro
        float ribCoord = (abs(n.y) > 0.5) ? vLocalPos.x * 2.2 : (vLocalPos.x + vLocalPos.z) * 1.65;
        float rib = sin(ribCoord * 3.14159);
        float ribShade = 0.90 + 0.10 * rib;
        float panelBand = 1.0 - smoothstep(0.47, 0.495, abs(fract(vLocalPos.y * 0.28) - 0.5));
        if (uUseSurfaceTex > 0.5) {
            vec2 wallUV = (abs(n.y) > 0.5) ? (vLocalPos.xz / 7.2) : ((abs(n.x) > 0.5) ? (vLocalPos.zy / 7.2) : (vLocalPos.xy / 7.2));
            vec3 wallTex = texture(uSurfaceTex, wallUV).rgb;
            float wallLuma = dot(wallTex, vec3(0.299, 0.587, 0.114));
            vec3 tinted = mix(baseCol, wallTex * vec3(1.12, 1.18, 1.28), 0.36) * mix(0.88, 1.08, wallLuma);
            baseCol = tinted;
            rough = clamp(rough + (0.5 - wallLuma) * 0.08, 0.32, 0.88);
        }
        baseCol *= ribShade * mix(0.88, 1.0, panelBand);
        rough = clamp(rough + rib * 0.06, 0.32, 0.88);
    } else if (uMaterialKind > 3.5 && uMaterialKind < 4.5) {
        // Concreto de hangar: hangar_concrete.jpg es oscura -> usar como mapa de desgaste sobre base clara
        vec2 slab = abs(fract(vLocalPos.xz * 0.25) - 0.5);
        float joint = 1.0 - smoothstep(0.478, 0.497, max(slab.x, slab.y));
        if (uUseSurfaceTex > 0.5) {
            vec2 floorUV = (vLocalPos.xz * uTexScale.xz) / 7.5;
            vec3 concreteTex = texture(uSurfaceTex, floorUV).rgb;
            float wear = dot(concreteTex, vec3(0.299, 0.587, 0.114));
            baseCol = baseCol * mix(0.82, 1.08, wear) * mix(0.88, 1.02, joint);
            rough = clamp(rough + (0.5 - wear) * 0.14 + (1.0 - joint) * 0.10, 0.38, 0.94);
        } else {
            float grain = fract(sin(dot(floor(vLocalPos.xz * 3.5), vec2(12.9898, 78.233))) * 43758.5453);
            baseCol *= mix(0.82, 1.02, joint) * (0.94 + 0.10 * grain);
            rough = clamp(rough + (1.0 - joint) * 0.12, 0.35, 0.94);
        }
    } else if (uMaterialKind > 2.5 && uMaterialKind < 3.5) {
        // Tren de aterrizaje multi-material en un solo batch (0 draw calls extra)
        if (vMatCode < 1.5) {
            baseCol = vec3(0.133, 0.149, 0.169); // Neumático goma mate #22262B
            metal = 0.04;
            rough = 0.88;
        } else if (vMatCode < 2.5) {
            baseCol = vec3(0.722, 0.761, 0.800); // Rin aluminio satinado #B8C2CC
            metal = 0.80;
            rough = 0.30;
        } else if (vMatCode < 3.5) {
            baseCol = vec3(0.498, 0.541, 0.588); // Montante/horquilla gris claro #7F8A96
            metal = 0.45;
            rough = 0.46;
        } else {
            baseCol = vec3(0.796, 0.831, 0.863); // Pistón oleo inferior brillante #CBD4DC
            metal = 0.90;
            rough = 0.18;
        }
    }

    // Sombra recibida (PCF 4 en Alto/Ultra)
    float shadow = 0.0;
    if (uShadowMode >= 1.5) {
        vec3 proj = vLightPos.xyz / vLightPos.w * 0.5 + 0.5;
        if (proj.x >= 0.0 && proj.x <= 1.0 && proj.y >= 0.0 && proj.y <= 1.0 && proj.z <= 1.0) {
            vec2 texel = vec2(1.0 / 1024.0);
            float bias = 0.0020;
            float s = 0.0;
            s += (proj.z - bias > texture(uShadowMap, proj.xy + vec2(-0.5, -0.5) * texel).r) ? 1.0 : 0.0;
            s += (proj.z - bias > texture(uShadowMap, proj.xy + vec2( 0.5,  0.5) * texel).r) ? 1.0 : 0.0;
            shadow = s * 0.5 * 0.42;
        }
    }

    float stormDim = mix(1.0, 0.58, uStormFactor);
    vec3 sunCol = mix(vec3(1.0, 0.58, 0.28), vec3(1.0, 0.96, 0.90), smoothstep(-0.02, 0.35, l.y)) * stormDim;
    vec3 skyAmb = mix(vec3(0.08, 0.11, 0.17), mix(vec3(0.42, 0.55, 0.70), vec3(0.24, 0.29, 0.35), uStormFactor), uDayFactor);
    vec3 gndAmb = mix(vec3(0.04, 0.05, 0.06), vec3(0.20, 0.22, 0.20), uDayFactor);
    vec3 ambient = mix(gndAmb, skyAmb, n.y * 0.5 + 0.5);

    // Especular GGX simplificado + Fresnel
    vec3 f0 = mix(vec3(0.04), baseCol, metal);
    vec3 fresnel = f0 + (1.0 - f0) * pow(1.0 - hdv, 5.0);
    float dTerm = ggxDist(ndh, rough);
    vec3 spec = fresnel * dTerm * 0.28 * specScale * (1.0 - shadow) * sunCol * (0.2 + 0.9 * uDayFactor);

    // Reflejo de cielo/entorno en aluminio satinado y cristal de cabina
    vec3 refl = reflect(-v, n);
    vec3 envRefl = mix(gndAmb * 1.4, skyAmb * 1.35, smoothstep(-0.15, 0.65, refl.y));
    float envStrength = (uMaterialKind > 1.5 && uMaterialKind < 2.5) ? 0.72 : (metal * (1.0 - rough) * 0.45);

    vec3 diff = baseCol * (1.0 - metal * 0.45) * (ambient + sunCol * ndl * (1.0 - shadow) * (0.16 + 0.92 * uDayFactor));
    vec3 col = diff + spec + envRefl * envStrength * (0.3 + 0.7 * (1.0 - ndv)) + uEmissive;

    // Iluminación cenital cálida de showroom SOLO en la vista de Hangar (0 impacto durante vuelo)
    if (uHangarLightBoost > 0.01) {
        vec3 overheadDir = normalize(vec3(0.10, 0.96, 0.22));
        float ohNdl = max(dot(n, overheadDir), 0.0);
        vec3 ohHalf = normalize(overheadDir + v);
        float ohSpec = ggxDist(max(dot(n, ohHalf), 0.0), rough) * 0.14;
        float topFill = 0.28 + 0.44 * ohNdl;
        col += baseCol * vec3(1.00, 0.96, 0.90) * topFill * uHangarLightBoost * 0.52;
        col += fresnel * ohSpec * vec3(0.95, 0.97, 1.0) * uHangarLightBoost;
    }

    float dist = length(vWorldPos - uCamPos);
    float fogAmt = 1.0 - exp(-pow(dist * uFogDensity, 1.48));
    col = mix(col, uFogColor, clamp(fogAmt, 0.0, 0.92));

    fragColor = vec4(col, uColor.a);
}
"""

    // ---------- 6. MAPA DE SOMBRAS DIRECCIONAL ----------
    const val SHADOW_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
uniform mat4 uLightMVP;
void main() {
    gl_Position = uLightMVP * vec4(aPos, 1.0);
}
"""

    const val SHADOW_FRAG = """#version 300 es
precision highp float;
void main() { }
"""

    // ---------- 7. PANEL DE INSTRUMENTOS 3D (CANVAS A TEXTURA) ----------
    const val TEX_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUv;
uniform mat4 uModel;
uniform mat4 uViewProj;
out vec2 vUv;
void main() {
    vUv = aUv;
    gl_Position = uViewProj * uModel * vec4(aPos, 1.0);
}
"""

    const val TEX_FRAG = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uTexture;
out vec4 fragColor;
void main() {
    fragColor = texture(uTexture, vUv);
}
"""

    // ---------- 8. LÍNEAS / ESTELAS / TRAYECTORIA 3D ----------
    const val LINE_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
uniform mat4 uViewProj;
void main() {
    gl_Position = uViewProj * vec4(aPos, 1.0);
}
"""

    const val LINE_FRAG = """#version 300 es
precision highp float;
uniform vec4 uColor;
out vec4 fragColor;
void main() {
    fragColor = uColor;
}
"""

    // ---------- 9. POSTPROCESO: ACES, BLOOM CONTENIDO (ULTRA), VIÑETA, LLUVIA Y LENS FLARE ----------
    const val POST_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
out vec2 vUv;
void main() {
    vUv = aUv;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

    const val POST_FRAG = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uSceneTex;
uniform vec2 uSunScreenPos;
uniform float uSunVisibility;
uniform float uRainIntensity;
uniform float uTime;
uniform float uPostMode; // 0=básico gamma, 1=ACES+lluvia+flare, 2=ACES+bloom contenido+lluvia+flare
out vec4 fragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

vec3 acesToneMap(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

void main() {
    vec2 uv = vUv;

    if (uRainIntensity > 0.05 && uPostMode >= 1.0) {
        vec2 grid = uv * vec2(18.0, 10.0) + vec2(0.0, uTime * 3.8);
        vec2 id = floor(grid);
        vec2 f = fract(grid) - 0.5;
        float r = hash21(id);
        if (r > 1.0 - uRainIntensity * 0.52) {
            vec2 offset = (vec2(hash21(id + 1.3), hash21(id + 4.7)) - 0.5) * 0.55;
            float d = length((f - offset) * vec2(1.0, 1.9));
            if (d < 0.14) {
                uv += normalize(f - offset + vec2(0.001)) * (0.14 - d) * 0.055 * uRainIntensity;
            }
        }
    }

    vec3 col = texture(uSceneTex, clamp(uv, 0.001, 0.999)).rgb;

    // Bloom contenido solo en Ultra (para luces de pista, PAPI y postcombustión)
    if (uPostMode >= 1.8) {
        vec2 texel = vec2(1.0 / 640.0, 1.0 / 360.0);
        vec3 s1 = texture(uSceneTex, uv + vec2(texel.x * 2.0, 0.0)).rgb;
        vec3 s2 = texture(uSceneTex, uv - vec2(texel.x * 2.0, 0.0)).rgb;
        vec3 s3 = texture(uSceneTex, uv + vec2(0.0, texel.y * 2.0)).rgb;
        vec3 s4 = texture(uSceneTex, uv - vec2(0.0, texel.y * 2.0)).rgb;
        vec3 bloom = (max(s1 - 1.05, 0.0) + max(s2 - 1.05, 0.0) + max(s3 - 1.05, 0.0) + max(s4 - 1.05, 0.0)) * 0.25;
        col += bloom * 0.36;
    }

    // Destello solar suave en Alto/Ultra
    if (uPostMode >= 1.0 && uSunVisibility > 0.01) {
        vec2 sunVec = uv - uSunScreenPos;
        float dSun = length(sunVec);
        vec3 flare = vec3(1.0, 0.88, 0.68) * exp(-dSun * 6.5) * 0.16;
        vec2 ghostUv = vec2(1.0) - uSunScreenPos;
        float dGhost = length(uv - mix(uSunScreenPos, ghostUv, 0.62));
        flare += vec3(0.45, 0.65, 0.85) * exp(-dGhost * 14.0) * 0.08;
        col += flare * uSunVisibility;
    }

    if (uPostMode >= 1.0) {
        col = acesToneMap(col);
        float distCenter = length(vUv - vec2(0.5));
        float vignette = smoothstep(0.96, 0.42, distCenter);
        col *= mix(0.87, 1.0, vignette);
    } else {
        col = clamp(col, 0.0, 1.0);
    }
    col = pow(col, vec3(1.0 / 2.2));

    fragColor = vec4(col, 1.0);
}
"""

    // ---------- 10. MUNDO VIVO ULTRA INSTANCIADO (CIUDADES, AUTOS, PANELES, MOLINOS, NUCLEARES, BARCOS) ----------
    const val INST_LIT_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec4 aInstPosScale; // xyz = base world pos, w = uniform scale
layout(location = 3) in vec4 aInstRotTint;  // x = yawRad, y = phase/speed, z = heightScale, w = tintSeed
uniform mat4 uViewProj;
uniform vec3 uCamPos;
uniform float uMaxDist;
uniform float uTime;
uniform float uSpinMode; // 0=estático, 1=aspas molino Z, 2=vehículo Z, 3=barco sobre agua, 4=vapor ascendente
out vec3 vLocalPos;
out vec3 vWorldPos;
out vec3 vNormal;
out float vTint;
out float vFade;
out float vPlumeAlpha;
void main() {
    float dist = length(aInstPosScale.xz - uCamPos.xz);
    float fade = smoothstep(uMaxDist, uMaxDist * 0.85, dist);
    float s = aInstPosScale.w * fade;
    float sy = s * max(0.25, aInstRotTint.z);
    vec3 p = aPos;
    vec3 n = aNormal;
    vPlumeAlpha = 1.0;

    if (uSpinMode > 0.5 && uSpinMode < 1.5) {
        // Rotación de aspas de aerogenerador 100% en GPU
        float ang = uTime * (1.1 + aInstRotTint.y * 0.45) + aInstRotTint.w * 6.283;
        float ca = cos(ang); float sa = sin(ang);
        p = vec3(p.x * ca - p.y * sa, p.x * sa + p.y * ca, p.z);
        n = vec3(n.x * ca - n.y * sa, n.x * sa + n.y * ca, n.z);
    } else if (uSpinMode > 3.5) {
        // Vapor ascendente continuo de torres nucleares (0% CPU)
        float cycle = fract(uTime * 0.085 + aInstRotTint.w);
        float spread = 0.85 + cycle * 2.15;
        p = vec3(p.x * spread + sin(uTime * 0.4 + cycle * 4.0) * 14.0 * cycle, p.y * (0.7 + cycle * 1.4), p.z * spread);
        vPlumeAlpha = (1.0 - cycle) * smoothstep(0.0, 0.14, cycle) * 0.42;
        vLocalPos = aPos;
        vWorldPos = aInstPosScale.xyz + p + vec3(cycle * 38.0, cycle * 155.0, cycle * 18.0);
        vNormal = normalize(n);
        vTint = aInstRotTint.w;
        vFade = fade;
        gl_Position = uViewProj * vec4(vWorldPos, 1.0);
        return;
    }

    float yaw = aInstRotTint.x;
    float cy = cos(yaw); float siny = sin(yaw);
    vec3 rp = vec3(p.x * s * cy + p.z * s * siny, p.y * sy, -p.x * s * siny + p.z * s * cy);
    vec3 rn = vec3(n.x * cy + n.z * siny, n.y, -n.x * siny + n.z * cy);

    vec3 wp = aInstPosScale.xyz + rp;
    if (uSpinMode > 1.5 && uSpinMode < 2.5) {
        float travel = sin(uTime * aInstRotTint.y + aInstRotTint.w * 6.283) * 95.0;
        wp.x += siny * travel;
        wp.z += cy * travel;
    } else if (uSpinMode > 2.5 && uSpinMode < 3.5) {
        float drift = sin(uTime * 0.045 * max(0.4, aInstRotTint.y) + aInstRotTint.w * 6.283) * 280.0;
        wp.x += siny * drift;
        wp.z += cy * drift;
        wp.y += sin(uTime * 1.2 + aInstRotTint.w * 12.0) * 0.35;
    }

    vLocalPos = aPos;
    vWorldPos = wp;
    vNormal = normalize(rn);
    vTint = aInstRotTint.w;
    vFade = fade;
    gl_Position = uViewProj * vec4(wp, 1.0);
}
"""

    const val INST_LIT_FRAG = """#version 300 es
precision highp float;
in vec3 vLocalPos;
in vec3 vWorldPos;
in vec3 vNormal;
in float vTint;
in float vFade;
in float vPlumeAlpha;
uniform vec4 uBaseColor;
uniform vec4 uAltColor;
uniform float uKind; // 0=edificio c/ventanas, 1=auto, 2=solar, 3=torre/concreto, 4=barco/puerto, 5=estela, 6=vapor, 7=carretera
uniform vec3 uSunDir;
uniform vec3 uCamPos;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform float uDayFactor;
uniform float uTime;
out vec4 fragColor;
void main() {
    if (vFade < 0.04) discard;
    if (uKind > 5.5 && uKind < 6.5) {
        fragColor = vec4(0.92, 0.94, 0.97, vPlumeAlpha * vFade);
        return;
    }
    if (uKind > 4.5 && uKind < 5.5) {
        fragColor = vec4(0.86, 0.93, 0.98, 0.42 * vFade);
        return;
    }

    vec3 n = normalize(vNormal);
    vec3 l = normalize(uSunDir);
    vec3 v = normalize(uCamPos - vWorldPos);
    vec3 h = normalize(l + v);
    float ndl = max(dot(n, l), 0.0);
    float ndh = max(dot(n, h), 0.0);

    vec3 base = mix(uBaseColor.rgb, uAltColor.rgb, vTint);
    vec3 emissive = vec3(0.0);

    if (uKind < 0.5) {
        float isWall = step(abs(n.y), 0.5);
        float wx = step(0.30, fract(vLocalPos.x * 0.24));
        float wy = step(0.36, fract(vLocalPos.y * 0.14));
        float winHash = fract(sin(dot(floor(vec2(vLocalPos.x * 0.24, vLocalPos.y * 0.14)) + vTint * 19.0, vec2(12.9898, 78.233))) * 43758.5453);
        float lit = isWall * wx * wy * step(0.45, winHash) * (1.0 - smoothstep(0.15, 0.55, uDayFactor));
        emissive = vec3(1.0, 0.80, 0.48) * lit * 1.15;
        float glassDark = isWall * wx * wy * 0.36;
        base *= (1.0 - glassDark);
        // Pequeña baliza aérea mate (#C83E37) exclusivamente en la punta de la antena (sin teñir torre ni azotea)
        bool onSpireA = (vLocalPos.y > 166.9 && vLocalPos.y < 169.0 && abs(vLocalPos.x) < 1.3 && abs(vLocalPos.z) < 1.3);
        bool onSpireB = (vLocalPos.y > 224.9 && vLocalPos.y < 227.2 && abs(vLocalPos.x) < 1.4 && abs(vLocalPos.z) < 1.4);
        if (onSpireA || onSpireB) {
            float blink = step(0.50, sin(uTime * 2.8 + vTint * 12.0));
            base = vec3(0.42, 0.14, 0.13);
            emissive = vec3(0.784, 0.243, 0.216) * (0.28 + 0.58 * blink);
        }
    } else if (uKind > 1.5 && uKind < 2.5) {
        vec2 grid = abs(fract(vLocalPos.xz * 0.45) - 0.5);
        float frame = step(0.45, max(grid.x, grid.y));
        base = mix(vec3(0.05, 0.13, 0.27), vec3(0.52, 0.56, 0.62), frame);
        emissive += vec3(0.30, 0.42, 0.58) * pow(ndh, 32.0) * uDayFactor * 0.85;
    } else if (uKind > 6.5) {
        // Carretera asfalto mate continua sobre terreno + faldones oscuros de terraplén
        float grain = fract(sin(dot(floor(vWorldPos.xz * 0.6), vec2(12.9898, 78.233))) * 43758.5453);
        vec3 asphalt = vec3(0.165, 0.175, 0.195) + (grain - 0.5) * 0.025;
        vec3 embankment = vec3(0.24, 0.23, 0.21);
        float isTop = smoothstep(0.45, 0.72, abs(n.y));
        base = mix(embankment, asphalt, isTop);
    }

    vec3 amb = mix(vec3(0.06, 0.09, 0.14), vec3(0.36, 0.46, 0.58), uDayFactor);
    vec3 sunCol = mix(vec3(1.0, 0.55, 0.28), vec3(1.0, 0.96, 0.90), smoothstep(-0.02, 0.35, l.y));
    float spec = pow(ndh, 24.0) * ((uKind > 0.5 && uKind < 2.5) ? 0.55 : 0.12) * uDayFactor;
    vec3 col = base * (amb + sunCol * ndl * (0.20 + 0.95 * uDayFactor)) + sunCol * spec + emissive;

    float dist = length(vWorldPos - uCamPos);
    float fogAmt = 1.0 - exp(-pow(dist * uFogDensity, 1.48));
    col = mix(col, uFogColor, clamp(fogAmt, 0.0, 0.92));
    fragColor = vec4(col, uBaseColor.a);
}
"""
}
