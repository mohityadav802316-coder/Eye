#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform vec2 uResolution;
uniform float uTime;
uniform vec2 uGaze;          // [-1.0, 1.0] yaw/pitch target from gyro + idle + touch
uniform float uBlink;        // 0.0 = open, 1.0 = closed
uniform float uPupilSize;    // 0.16 .. 0.42 animated aperture radius
uniform float uQuality;      // 0.0 = LOW, 1.0 = MEDIUM, 2.0 = HIGH
uniform float uHudIntensity; // 0.0 .. 1.0 minimal AI HUD opacity
uniform float uOffsetX;      // 0.0 .. 1.0 launcher page parallax

const float PI = 3.14159265359;
const float TAU = 6.28318530718;

// Fast deterministic hash without trigonometric banding on mobile GPUs
float hash21(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(hash21(i + vec2(0.0, 0.0)), hash21(i + vec2(1.0, 0.0)), u.x),
        mix(hash21(i + vec2(0.0, 1.0)), hash21(i + vec2(1.0, 1.0)), u.x),
        u.y
    );
}

float fbm(vec2 p, int octaves) {
    float value = 0.0;
    float amp = 0.5;
    mat2 rot = mat2(0.80, 0.60, -0.60, 0.80);
    for (int i = 0; i < 5; i++) {
        if (i >= octaves) break;
        value += amp * noise(p);
        p = rot * p * 2.04 + vec2(13.7, 7.3);
        amp *= 0.5;
    }
    return value;
}

mat3 rotX(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat3(
        1.0, 0.0, 0.0,
        0.0,   c,  -s,
        0.0,   s,   c
    );
}

mat3 rotY(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat3(
          c, 0.0,   s,
        0.0, 1.0, 0.0,
         -s, 0.0,   c
    );
}

mat2 rot2(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat2(c, -s, s, c);
}

float safePow(float base, float exponent) {
    return pow(max(base, 0.0001), exponent);
}

// Signed distance to a regular octagon (mechanical iris aperture)
float sdOctagon(vec2 p, float r) {
    const vec3 k = vec3(-0.9238795325, 0.3826834323, 0.4142135623);
    p = abs(p);
    p -= 2.0 * min(dot(vec2(k.x, k.y), p), 0.0) * vec2(k.x, k.y);
    p -= 2.0 * min(dot(vec2(-k.x, k.y), p), 0.0) * vec2(-k.x, k.y);
    p -= vec2(clamp(p.x, -k.z * r, k.z * r), r);
    return length(p) * sign(p.y);
}

// Ray-sphere intersection centered at origin
float intersectSphere(vec3 ro, vec3 rd, float radius) {
    float b = dot(ro, rd);
    float c = dot(ro, ro) - radius * radius;
    float h = b * b - c;
    if (h < 0.0) return -1.0;
    float t = -b - sqrt(max(h, 0.0));
    return t > 0.0 ? t : -1.0;
}

// Evaluate subtle red volumetric smoke around the socket
vec3 computeSmoke(vec2 p, float t, int octaves) {
    if (octaves <= 1) {
        return vec3(0.0);
    }
    vec2 sp = p * vec2(1.15, 0.92);
    float drift1 = fbm(sp * 1.45 + vec2(t * 0.07, -t * 0.05), octaves);
    float drift2 = fbm(sp * 2.1 - vec2(t * 0.04, t * 0.09) + drift1 * 0.85, octaves);
    float radial = length(p * vec2(0.88, 1.05));
    float ringMask = smoothstep(0.32, 0.72, radial) * (1.0 - smoothstep(0.75, 1.55, radial));
    float density = smoothstep(0.42, 0.88, drift2) * ringMask;
    vec3 darkMist = vec3(0.28, 0.012, 0.020);
    vec3 hotMist = vec3(0.75, 0.045, 0.060);
    return mix(darkMist, hotMist, drift1) * density * 0.48;
}

// Evaluate mechanical eyelids signed distance field
// Returns vec2(signedDist, upperFlag): negative = open cavity, positive = metallic eyelid plate
vec2 evalEyelids(vec2 p, float blink) {
    float openH = mix(0.40, 0.008, smoothstep(0.0, 1.0, clamp(blink, 0.0, 1.0)));
    float halfW = 0.74;

    // Slight predatory inward slant so the eye feels menacing, never cartoon round
    float nx = clamp(p.x / halfW, -1.0, 1.0);
    float archCurve = max(0.0, 1.0 - nx * nx);
    float upperEdge = openH * safePow(archCurve, 0.62) + 0.025 * p.x;
    float lowerEdge = -openH * 0.84 * safePow(archCurve, 0.70) + 0.018 * p.x;

    // Sharpen outer corners slightly
    float cornerFade = smoothstep(halfW + 0.08, halfW - 0.06, abs(p.x));
    upperEdge *= mix(0.25, 1.0, cornerFade);
    lowerEdge *= mix(0.25, 1.0, cornerFade);

    float dUpper = p.y - upperEdge;
    float dLower = lowerEdge - p.y;
    if (dUpper > dLower) {
        return vec2(dUpper, 1.0);
    }
    return vec2(dLower, -1.0);
}

// Evaluate minimal futuristic AI HUD overlay (thin razor reticles)
vec3 computeHud(vec2 p, float t, vec2 gaze) {
    vec3 hud = vec3(0.0);
    float r = length(p);
    float ang = atan(p.y, p.x);

    // Outer razor-thin broken tracking ring
    float ring1 = smoothstep(0.0045, 0.0009, abs(r - 0.89));
    float arcMask1 = smoothstep(0.25, 0.45, sin(ang * 4.0 + t * 0.14));
    hud += vec3(0.65, 0.04, 0.06) * ring1 * arcMask1 * 0.34;

    // Inner counter-rotating tick ring
    float ring2 = smoothstep(0.0032, 0.0007, abs(r - 0.79));
    float ticks = smoothstep(0.92, 0.99, sin(ang * 36.0 - t * 0.22));
    hud += vec3(0.90, 0.08, 0.10) * ring2 * ticks * 0.26;

    // Subtle gaze-tracking micro crosshair near center
    vec2 target = p - gaze * 0.16;
    float crossR = length(target);
    float crossRing = smoothstep(0.003, 0.0007, abs(crossR - 0.11));
    float crossArc = smoothstep(0.55, 0.72, abs(sin(atan(target.y, target.x) * 2.0)));
    hud += vec3(1.0, 0.14, 0.16) * crossRing * crossArc * 0.14;

    // Minimal corner L-brackets around horizontal axis
    vec2 ap = abs(p);
    float bx = smoothstep(0.004, 0.0008, abs(ap.x - 0.98)) * smoothstep(0.10, 0.02, ap.y);
    float by = smoothstep(0.004, 0.0008, abs(ap.y - 0.56)) * smoothstep(0.08, 0.02, abs(ap.x - 0.90));
    hud += vec3(0.75, 0.05, 0.07) * (bx + by) * 0.22;

    // Subtle horizontal scan pulse
    float scanY = fract(t * 0.12) * 2.2 - 1.1;
    float scanLine = smoothstep(0.015, 0.0, abs(p.y - scanY)) * smoothstep(0.95, 0.2, abs(p.x));
    hud += vec3(0.55, 0.02, 0.04) * scanLine * 0.06;

    return hud;
}

// Compute the full cybernetic eyeball shading inside the 3D sphere
vec3 shadeEyeball(vec3 worldPos, vec3 N, vec3 V, float t, float pupilSize, int octaves) {
    // Rotate sphere coordinates into eyeball-local gaze space
    float maxYaw = 0.56;
    float maxPitch = 0.40;
    vec3 localP = rotX(uGaze.y * maxPitch) * rotY(-uGaze.x * maxYaw) * normalize(worldPos);
    vec2 eyeUv = localP.xy;
    float facingFront = smoothstep(-0.1, 0.3, localP.z);

    float irisRadius = 0.445;
    float r = length(eyeUv);
    float ang = atan(eyeUv.y, eyeUv.x);

    // Key & rim directional lights for cinematic villain lighting
    vec3 keyLight = normalize(vec3(0.55, 0.62, 0.72));
    vec3 rimLight = normalize(vec3(-0.78, -0.35, 0.38));
    vec3 fillLight = normalize(vec3(-0.35, 0.75, 0.55));

    // ---- 1. Metallic Carbon-Alloy Sclera ----
    float weave = sin(localP.x * 115.0) * sin(localP.y * 115.0);
    float scleraNoise = fbm(localP.xy * 11.0 + vec2(3.1, -1.7), max(2, octaves - 1));
    vec3 scleraBase = mix(vec3(0.022, 0.022, 0.028), vec3(0.075, 0.074, 0.084), scleraNoise);
    scleraBase += vec3(0.009, 0.009, 0.012) * weave * 0.45;

    // Embedded cybernetic micro-conduit veins pulsing faint crimson near limbus
    float veinAngle = ang + (fbm(localP.xy * 7.5 + vec2(t * 0.03), 3) - 0.5) * 1.4;
    float vein = safePow(abs(sin(veinAngle * 14.0)), 18.0);
    float veinPulse = 0.72 + 0.28 * sin(t * 2.1 - r * 10.0);
    float veinMask = smoothstep(irisRadius - 0.01, irisRadius + 0.06, r)
        * (1.0 - smoothstep(irisRadius + 0.08, 0.90, r));
    scleraBase += vec3(0.85, 0.035, 0.045) * vein * veinMask * veinPulse * 0.58;

    // Subtle deep crimson subsurface bounce bleeding out onto sclera around iris
    float limbusScatter = exp(-max(0.0, r - irisRadius) * 8.0) * smoothstep(irisRadius - 0.03, irisRadius + 0.01, r);
    scleraBase += vec3(0.45, 0.015, 0.022) * limbusScatter * 0.65;

    float diffKey = max(dot(N, keyLight), 0.0);
    float diffRim = max(dot(N, rimLight), 0.0);
    float fresnel = safePow(1.0 - max(dot(N, V), 0.0), 4.0);
    vec3 Hkey = normalize(keyLight + V);
    vec3 Hfill = normalize(fillLight + V);
    float specSclera = safePow(max(dot(N, Hkey), 0.0), 72.0) * 0.55;

    vec3 color = scleraBase * (0.35 + diffKey * 0.85)
        + vec3(0.55, 0.03, 0.05) * diffRim * 0.30
        + vec3(0.95, 0.92, 0.96) * specSclera
        + vec3(0.48, 0.03, 0.05) * fresnel * 0.62;

    // ---- 2. Refractive Corneal Dome + Glowing Deep-Red Iris ----
    float irisMask = (1.0 - smoothstep(irisRadius - 0.016, irisRadius + 0.008, r)) * facingFront;
    if (irisMask > 0.001) {
        // Compute slight convex cornea refraction parallax
        vec2 refractDir = -normalize(V.xy - eyeUv * 0.45 + vec2(0.0001));
        vec2 refrUv = eyeUv + refractDir * (0.048 * (1.0 - smoothstep(0.0, irisRadius, r)));
        float rr = length(refrUv);
        float rang = atan(refrUv.y, refrUv.x);

        // Slow counter-rotating cybernetic iris layers
        vec2 rotA = rot2(t * 0.16) * refrUv;
        vec2 rotB = rot2(-t * 0.24) * refrUv;
        float angA = atan(rotA.y, rotA.x);
        float angB = atan(rotB.y, rotB.x);

        // High-frequency radial energy fibers
        float fibers1 = fbm(vec2(angA * 9.0, rr * 18.0 + t * 0.04), octaves);
        float fibers2 = fbm(vec2(rang * 20.0, rr * 12.0 - t * 0.06), max(2, octaves - 1));
        float streaks = safePow(0.5 + 0.5 * sin(angA * 28.0 + fibers1 * 3.4), 2.4);

        // Concentric glowing energy rings
        float normR = clamp((rr - pupilSize) / max(irisRadius - pupilSize, 0.001), 0.0, 1.0);
        float energyRing1 = smoothstep(0.045, 0.0, abs(normR - 0.34));
        float energyRing2 = smoothstep(0.025, 0.0, abs(normR - 0.72));
        float segmentMask = smoothstep(0.15, 0.45, sin(angB * 8.0));

        // Core menacing red palette: obsidian outer -> blood crimson -> hot ember inner ring
        vec3 irisOuter = vec3(0.08, 0.004, 0.008);
        vec3 irisMid = vec3(0.72, 0.015, 0.025);
        vec3 irisHot = vec3(1.85, 0.16, 0.08);
        vec3 irisEmber = vec3(2.35, 0.42, 0.18);

        float pulse = 0.88 + 0.12 * sin(t * 2.4);
        vec3 irisCol = mix(irisHot, irisMid, smoothstep(0.02, 0.58, normR));
        irisCol = mix(irisCol, irisOuter, smoothstep(0.58, 1.0, normR));
        irisCol *= (0.48 + 0.95 * fibers1 * 0.75 + 0.72 * streaks * 0.65 + 0.30 * fibers2);
        irisCol += irisEmber * energyRing1 * (0.42 + 0.35 * segmentMask) * pulse;
        irisCol += vec3(1.35, 0.08, 0.10) * energyRing2 * (0.28 + 0.25 * sin(angA * 16.0));

        // Dark beveled mechanical limbal ring separating iris from titanium sclera
        float limbus = smoothstep(irisRadius - 0.055, irisRadius - 0.005, rr);
        irisCol = mix(irisCol, vec3(0.015, 0.004, 0.006), limbus * 0.92);

        // ---- 3. Octagonal Mechanical Pupil Aperture ----
        float pupilDist = sdOctagon(rot2(t * 0.09) * refrUv, pupilSize);
        float pupilEdgeGlow = exp(-max(0.0, pupilDist) * 44.0) * smoothstep(-0.015, 0.004, pupilDist);
        irisCol += vec3(2.2, 0.26, 0.12) * pupilEdgeGlow * (0.88 + 0.12 * sin(t * 3.1));

        // Bevel ring inside pupil rim
        float apertureBevel = smoothstep(0.018, 0.002, abs(pupilDist - 0.022));
        irisCol += vec3(0.32, 0.08, 0.09) * apertureBevel * 0.55;

        // Abyssal void pupil center with faint inner red core dot
        float pupilMask = 1.0 - smoothstep(-0.008, 0.007, pupilDist);
        float coreDot = exp(-rr * rr * 520.0) * (0.25 + 0.18 * sin(t * 4.0));
        vec3 pupilCol = vec3(0.004, 0.0, 0.001) + vec3(0.85, 0.04, 0.05) * coreDot;
        irisCol = mix(irisCol, pupilCol, pupilMask);

        // Slight corneal curvature lighting & soft glass reflection dome
        vec3 corneaNormal = normalize(N + vec3(eyeUv * 0.35, 0.0));
        float corneaSpec1 = safePow(max(dot(corneaNormal, Hkey), 0.0), 160.0);
        float corneaSpec2 = safePow(max(dot(corneaNormal, Hfill), 0.0), 42.0);
        float corneaFresnel = safePow(1.0 - max(dot(corneaNormal, V), 0.0), 3.4);

        // Curved studio reflection strip across glass cornea for unmistakable 3D volume
        float studioArc = smoothstep(0.11, 0.015, abs(length(eyeUv - vec2(-0.18, 0.20)) - 0.14))
            * smoothstep(0.28, -0.05, eyeUv.x) * smoothstep(-0.02, 0.32, eyeUv.y);

        irisCol += vec3(1.45, 1.32, 1.36) * corneaSpec1 * 1.15;
        irisCol += vec3(0.85, 0.20, 0.22) * corneaSpec2 * 0.28;
        irisCol += vec3(1.15, 0.90, 0.92) * studioArc * 0.22;
        irisCol += vec3(0.95, 0.08, 0.10) * corneaFresnel * 0.34;

        color = mix(color, irisCol, irisMask);
    }

    return color;
}

// Shade the dark armored mechanical eyelids casting AO over the eyeball
vec3 shadeEyelids(vec2 p, vec2 lidInfo, float t, int octaves) {
    float d = lidInfo.x;
    float isUpper = lidInfo.y;

    // Brushed titanium grain
    float grain = fbm(vec2(p.x * 16.0, p.y * 58.0), max(2, octaves - 1));
    float seam = smoothstep(0.012, 0.002, abs(abs(p.y) - 0.44 - abs(p.x) * 0.08));
    float sideSeam = smoothstep(0.010, 0.002, abs(abs(p.x) - 0.46));

    // Chamfered 3D normal approximation along lid lip
    float bevel = smoothstep(0.0, 0.085, d);
    vec3 lidNormal = normalize(vec3(
        p.x * 0.55,
        isUpper * (0.85 - bevel * 0.65),
        0.52 + bevel * 0.48
    ));
    vec3 V = vec3(0.0, 0.0, 1.0);
    vec3 L1 = normalize(vec3(0.45, 0.72, 0.65));
    vec3 L2 = normalize(vec3(-0.62, -0.45, 0.40));
    vec3 H1 = normalize(L1 + V);

    float diff = max(dot(lidNormal, L1), 0.0);
    float spec = safePow(max(dot(lidNormal, H1), 0.0), 42.0);
    float rim = safePow(max(dot(lidNormal, L2), 0.0), 2.0);

    vec3 gunmetal = mix(vec3(0.018, 0.018, 0.022), vec3(0.068, 0.068, 0.080), grain);
    // Fade outer eyelid plate cleanly into pure AMOLED black (#000000)
    float socketFade = 1.0 - smoothstep(0.58, 1.08, length(p * vec2(0.84, 1.12)));

    vec3 lidCol = gunmetal * (0.28 + diff * 0.95)
        + vec3(0.48, 0.50, 0.58) * spec * 0.34
        + vec3(0.70, 0.04, 0.06) * rim * 0.28;

    // Dark recessed panel seams
    lidCol *= (1.0 - 0.65 * clamp(seam + sideSeam * 0.75, 0.0, 1.0));

    // Glowing deep-red bevel strip lining the inner mechanical eyelid lip
    float innerTrim = exp(-max(0.0, d) * 62.0) * smoothstep(0.82, 0.10, abs(p.x));
    float trimPulse = 0.85 + 0.15 * sin(t * 1.9);
    lidCol += vec3(1.45, 0.07, 0.09) * innerTrim * 0.72 * trimPulse;

    return lidCol * socketFade;
}

void main() {
    // Aspect-corrected centered coordinates; eye scales comfortably on tall phones like Moto G85
    vec2 res = max(uResolution, vec2(1.0));
    float minDim = min(res.x, res.y);
    vec2 p = (gl_FragCoord.xy - 0.5 * res) / minDim * 2.0;

    // Subtle launcher page parallax offset
    p.x += (uOffsetX - 0.5) * 0.12;

    // Scale eye nicely to fill portrait width with menacing presence
    float aspect = res.x / res.y;
    float eyeScale = aspect < 0.75 ? 1.12 : 1.02;
    p *= eyeScale;

    int octaves = uQuality < 0.5 ? 2 : (uQuality < 1.5 ? 3 : 5);
    float t = uTime;

    // Pure AMOLED black base (#000000)
    vec3 color = vec3(0.0);

    // Subtle red volumetric smoke drifting around armored socket
    color += computeSmoke(p, t, octaves);

    // Minimal futuristic HUD reticle behind/around outer rim
    if (uHudIntensity > 0.001) {
        color += computeHud(p, t, uGaze) * uHudIntensity;
    }

    // Ray-sphere intersection against 3D cybernetic eyeball
    vec3 ro = vec3(0.0, 0.0, 2.25);
    vec3 rd = normalize(vec3(p * 0.54, -1.0));
    float sphereRadius = 0.76;
    float hitT = intersectSphere(ro, rd, sphereRadius);

    vec3 eyeCol = vec3(0.0);
    if (hitT > 0.0) {
        vec3 hitPos = ro + rd * hitT;
        vec3 N = normalize(hitPos);
        vec3 V = -rd;
        eyeCol = shadeEyeball(hitPos, N, V, t, uPupilSize, octaves);

        // Soft cast shadow from outer rim socket
        float rimAO = smoothstep(0.95, 0.42, length(p * vec2(0.82, 1.0)));
        eyeCol *= mix(0.28, 1.0, rimAO);
    }

    // Mechanical armored eyelids overlapping eyeball
    vec2 lidInfo = evalEyelids(p, uBlink);
    float lidMask = smoothstep(-0.010, 0.012, lidInfo.x);

    // Eyelid cast ambient occlusion shadow onto upper/lower eyeball surface
    float lidShadow = smoothstep(-0.16, 0.01, lidInfo.x);
    eyeCol *= (1.0 - 0.78 * lidShadow);

    // Intense internal red glow bleeding slightly through slit when blinking
    float slitGlow = exp(-abs(lidInfo.x) * 32.0) * smoothstep(0.76, 0.05, abs(p.x)) * (1.0 - uBlink * 0.55);
    vec3 slitLight = vec3(1.15, 0.045, 0.06) * slitGlow * 0.42;

    if (hitT > 0.0 || lidMask > 0.001) {
        vec3 lidCol = shadeEyelids(p, lidInfo, t, octaves);
        color = max(color, vec3(0.0));
        vec3 compositeEye = mix(eyeCol, lidCol, lidMask) + slitLight * (1.0 - lidMask * 0.35);
        // Blend cleanly into pure AMOLED black outside socket
        float eyeAlpha = smoothstep(1.12, 0.64, length(p * vec2(0.80, 1.02)));
        color = mix(color, compositeEye, clamp(eyeAlpha, 0.0, 1.0));
    }

    // Subtle red ambient glow radiating around iris even across dark socket
    vec2 glowCenter = p - uGaze * 0.14;
    float aura = exp(-dot(glowCenter, glowCenter) * 3.8) * (1.0 - uBlink * 0.75);
    color += vec3(0.26, 0.009, 0.014) * aura;

    // Cinematic ACES-inspired filmic tonemap keeping deep blacks pure #000000
    color = max(color, vec3(0.0));
    color = (color * (2.51 * color + 0.03)) / (color * (2.43 * color + 0.59) + 0.14);

    // Gentle radial vignette forcing edges to true #000000 for OLED battery savings
    float vig = 1.0 - smoothstep(0.68, 1.48, length(p * vec2(0.86, 0.94)));
    color *= vig;

    // Clamp tiny near-black residue to exact zero so AMOLED pixels physically turn off
    color = max(color - vec3(0.0025), vec3(0.0));

    // Gamma encode (step-guarded against Adreno pow(0, y) NaN) + tiny hash dither for OLED gradients
    color = mix(vec3(0.0), pow(max(color, vec3(0.00001)), vec3(1.0 / 2.2)), step(vec3(0.0001), color));
    float dither = (hash21(gl_FragCoord.xy + fract(t) * 17.0) - 0.5) / 255.0;
    color = clamp(color + dither * smoothstep(0.0, 0.05, dot(color, vec3(0.333))), 0.0, 1.0);

    fragColor = vec4(color, 1.0);
}
