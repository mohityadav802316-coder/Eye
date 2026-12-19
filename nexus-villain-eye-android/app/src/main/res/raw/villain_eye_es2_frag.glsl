#version 100
precision mediump float;

varying vec2 vUv;

uniform vec2 uResolution;
uniform float uTime;
uniform vec2 uGaze;
uniform float uBlink;
uniform float uPupilSize;
uniform float uQuality;
uniform float uHudIntensity;
uniform float uOffsetX;

float safePow(float base, float exponent) {
    return pow(max(base, 0.0001), exponent);
}

float hash21(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123);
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

float fbm2(vec2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 3; i++) {
        v += a * noise(p);
        p = p * 2.05 + vec2(7.1, 3.7);
        a *= 0.5;
    }
    return v;
}

mat3 rotX(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat3(1.0, 0.0, 0.0, 0.0, c, -s, 0.0, s, c);
}

mat3 rotY(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat3(c, 0.0, s, 0.0, 1.0, 0.0, -s, 0.0, c);
}

float intersectSphere(vec3 ro, vec3 rd, float radius) {
    float b = dot(ro, rd);
    float c = dot(ro, ro) - radius * radius;
    float h = b * b - c;
    if (h < 0.0) return -1.0;
    float t = -b - sqrt(max(h, 0.0));
    return t > 0.0 ? t : -1.0;
}

void main() {
    vec2 res = max(uResolution, vec2(1.0));
    float minDim = min(res.x, res.y);
    vec2 p = (gl_FragCoord.xy - 0.5 * res) / minDim * 2.0;
    p.x += (uOffsetX - 0.5) * 0.12;
    float aspect = res.x / res.y;
    p *= (aspect < 0.75 ? 1.12 : 1.02);

    vec3 color = vec3(0.0);

    // Subtle HUD ring
    if (uHudIntensity > 0.01) {
        float hr = length(p);
        float ring = smoothstep(0.006, 0.001, abs(hr - 0.88));
        color += vec3(0.65, 0.04, 0.06) * ring * 0.25 * uHudIntensity;
    }

    vec3 ro = vec3(0.0, 0.0, 2.25);
    vec3 rd = normalize(vec3(p * 0.54, -1.0));
    float hitT = intersectSphere(ro, rd, 0.76);

    vec3 eyeCol = vec3(0.0);
    if (hitT > 0.0) {
        vec3 hitPos = ro + rd * hitT;
        vec3 N = normalize(hitPos);
        vec3 V = -rd;
        vec3 localP = rotX(uGaze.y * 0.40) * rotY(-uGaze.x * 0.56) * N;
        vec2 uv = localP.xy;
        float r = length(uv);
        float ang = atan(uv.y, uv.x);

        vec3 L = normalize(vec3(0.55, 0.62, 0.72));
        vec3 H = normalize(L + V);
        float diff = max(dot(N, L), 0.0);
        float spec = safePow(max(dot(N, H), 0.0), 64.0);
        float fresnel = safePow(1.0 - max(dot(N, V), 0.0), 3.5);

        vec3 sclera = vec3(0.045, 0.045, 0.052) * (0.35 + diff * 0.8) + vec3(0.45, 0.025, 0.04) * fresnel * 0.5;
        float irisRadius = 0.445;
        float irisMask = 1.0 - smoothstep(irisRadius - 0.015, irisRadius + 0.008, r);

        float fibers = fbm2(vec2(ang * 8.0, r * 14.0 + uTime * 0.05));
        float normR = clamp((r - uPupilSize) / max(irisRadius - uPupilSize, 0.001), 0.0, 1.0);
        vec3 iris = mix(vec3(1.5, 0.14, 0.08), vec3(0.55, 0.015, 0.02), smoothstep(0.05, 0.65, normR));
        iris = mix(iris, vec3(0.05, 0.003, 0.005), smoothstep(0.65, 1.0, normR));
        iris *= (0.55 + fibers * 0.85);

        float pupilMask = 1.0 - smoothstep(uPupilSize - 0.012, uPupilSize + 0.008, r);
        iris = mix(iris, vec3(0.004, 0.0, 0.001), pupilMask);
        iris += vec3(1.1, 0.95, 0.98) * spec * 0.7;

        eyeCol = mix(sclera, iris, irisMask);
    }

    // Mechanical eyelids
    float openH = mix(0.40, 0.01, clamp(uBlink, 0.0, 1.0));
    float nx = clamp(p.x / 0.74, -1.0, 1.0);
    float curve = safePow(max(0.0, 1.0 - nx * nx), 0.65);
    float dUpper = p.y - openH * curve;
    float dLower = -openH * 0.84 * curve - p.y;
    float dLid = max(dUpper, dLower);
    float lidMask = smoothstep(-0.01, 0.015, dLid);
    float lidShadow = smoothstep(-0.14, 0.01, dLid);
    eyeCol *= (1.0 - 0.75 * lidShadow);

    float trim = exp(-max(0.0, dLid) * 55.0) * smoothstep(0.80, 0.10, abs(p.x));
    vec3 lidCol = vec3(0.035, 0.035, 0.042) * (1.0 - smoothstep(0.55, 1.05, length(p)))
        + vec3(1.2, 0.06, 0.08) * trim * 0.65;

    float eyeAlpha = smoothstep(1.10, 0.62, length(p * vec2(0.80, 1.02)));
    color = mix(color, mix(eyeCol, lidCol, lidMask), clamp(eyeAlpha, 0.0, 1.0));

    float vig = 1.0 - smoothstep(0.68, 1.48, length(p));
    color *= vig;
    color = max(color - vec3(0.002), vec3(0.0));
    color = clamp(color, 0.0, 1.0);
    color = mix(vec3(0.0), pow(max(color, vec3(0.00001)), vec3(1.0 / 2.2)), step(vec3(0.0001), color));
    gl_FragColor = vec4(color, 1.0);
}
