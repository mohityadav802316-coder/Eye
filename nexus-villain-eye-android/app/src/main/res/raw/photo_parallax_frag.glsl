#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uImageTex;
uniform sampler2D uDepthTex;
uniform sampler2D uMaskTex;
uniform sampler2D uBgTex;

uniform vec2 uResolution;
uniform vec2 uImageSize;
uniform vec2 uGaze;              // Normalized tilt/touch parallax vector [-1, 1]
uniform float uTime;
uniform float uParallaxStrength; // 0.0 .. 1.5
uniform float uBlink;            // 0.0 .. 1.0 optional subtle eye pulse
uniform float uQuality;          // 0.0 = LOW, 1.0 = MEDIUM, 2.0 = HIGH
uniform float uKeepOriginal;     // 1.0 = untouched original photo
uniform float uCinematicLight;   // 1.0 = enabled
uniform float uDepthMotion;      // 1.0 = enabled
uniform float uEyeAnim;          // 1.0 = enabled
uniform float uPreviewMode;      // 0=3D, 1=Depth heatmap, 2=Layer mask, 3=Original
uniform float uOffsetX;          // Launcher page offset [0, 1]

float safePow(float b, float e) {
    return pow(max(b, 0.0001), e);
}

// Aspect-fill (centerCrop) UV mapping so images fill Moto G85 20:9 cleanly without distortion
vec2 computeCoverUv(vec2 screenUv, float overscan) {
    vec2 res = max(uResolution, vec2(1.0));
    vec2 img = max(uImageSize, vec2(1.0));
    float screenAspect = res.x / res.y;
    float imageAspect = img.x / img.y;

    vec2 uv = screenUv;
    // Flip Y because Android Bitmap uploads with origin at top-left
    uv.y = 1.0 - uv.y;
    uv = (uv - 0.5) * overscan + 0.5;

    if (screenAspect > imageAspect) {
        float scale = imageAspect / screenAspect;
        uv.y = (uv.y - 0.5) * scale + 0.5;
    } else {
        float scale = screenAspect / imageAspect;
        uv.x = (uv.x - 0.5) * scale + 0.5;
    }

    // Subtle horizontal launcher page offset
    uv.x += (uOffsetX - 0.5) * 0.025;
    return uv;
}

// Inferno-inspired pseudo-color ramp for Depth Map preview
vec3 infernoPalette(float t) {
    t = clamp(t, 0.0, 1.0);
    vec3 c0 = vec3(0.01, 0.00, 0.05);
    vec3 c1 = vec3(0.28, 0.04, 0.36);
    vec3 c2 = vec3(0.73, 0.14, 0.25);
    vec3 c3 = vec3(0.96, 0.51, 0.12);
    vec3 c4 = vec3(0.99, 0.96, 0.65);
    if (t < 0.25) return mix(c0, c1, t / 0.25);
    if (t < 0.50) return mix(c1, c2, (t - 0.25) / 0.25);
    if (t < 0.75) return mix(c2, c3, (t - 0.50) / 0.25);
    return mix(c3, c4, (t - 0.75) / 0.25);
}

// True Relief Parallax Occlusion Mapping (POM) with binary refinement
vec2 traceParallaxUv(vec2 baseUv, vec2 maxOffset, int steps) {
    float layerDepth = 1.0 / float(steps);
    float currentLayerDepth = 0.0;
    vec2 deltaUv = maxOffset * layerDepth;

    vec2 currUv = baseUv;
    float currentDepth = 1.0 - texture(uDepthTex, clamp(currUv, 0.002, 0.998)).r;

    for (int i = 0; i < 16; i++) {
        if (i >= steps) break;
        if (currentLayerDepth >= currentDepth) break;
        currUv -= deltaUv;
        currentDepth = 1.0 - texture(uDepthTex, clamp(currUv, 0.002, 0.998)).r;
        currentLayerDepth += layerDepth;
    }

    // 4-iteration binary refinement for crisp depth silhouettes (no staircase banding)
    vec2 prevUv = currUv + deltaUv;
    float minD = currentLayerDepth - layerDepth;
    float maxD = currentLayerDepth;
    for (int b = 0; b < 4; b++) {
        vec2 midUv = mix(prevUv, currUv, 0.5);
        float midLayer = mix(minD, maxD, 0.5);
        float midSample = 1.0 - texture(uDepthTex, clamp(midUv, 0.002, 0.998)).r;
        if (midSample > midLayer) {
            prevUv = midUv;
            minD = midLayer;
        } else {
            currUv = midUv;
            maxD = midLayer;
        }
    }
    return clamp(currUv, 0.002, 0.998);
}

void main() {
    // Mode 3 or Keep Original Unchanged: pixel-accurate unmodified image
    if (uKeepOriginal > 0.5 || uPreviewMode > 2.5) {
        vec2 rawUv = computeCoverUv(vUv, 1.0);
        fragColor = vec4(texture(uImageTex, clamp(rawUv, 0.001, 0.999)).rgb, 1.0);
        return;
    }

    // Mode 1: Depth map heatmap visualization
    if (uPreviewMode > 0.5 && uPreviewMode < 1.5) {
        vec2 uv = computeCoverUv(vUv, 1.0);
        float d = texture(uDepthTex, clamp(uv, 0.001, 0.999)).r;
        fragColor = vec4(infernoPalette(d), 1.0);
        return;
    }

    // Mode 2: Separated foreground/background layer mask inspection
    if (uPreviewMode >= 1.5 && uPreviewMode <= 2.5) {
        vec2 uv = computeCoverUv(vUv, 1.0);
        vec3 orig = texture(uImageTex, clamp(uv, 0.001, 0.999)).rgb;
        float m = texture(uMaskTex, clamp(uv, 0.001, 0.999)).r;
        vec3 bgTint = orig * 0.22 + vec3(0.02, 0.05, 0.14);
        vec3 fgTint = orig * 1.05 + vec3(0.28, 0.02, 0.04) * (1.0 - abs(m - 0.5) * 2.0);
        fragColor = vec4(mix(bgTint, fgTint, m), 1.0);
        return;
    }

    // Mode 0: True Multi-Layer Depth-Based 3D Parallax
    float strength = clamp(uParallaxStrength, 0.0, 1.5) * 0.058;
    float dolly = 0.0;
    vec2 idleDrift = vec2(0.0);
    if (uDepthMotion > 0.5) {
        dolly = sin(uTime * 0.65) * 0.018 * clamp(uParallaxStrength, 0.2, 1.2);
        idleDrift = vec2(sin(uTime * 0.42), cos(uTime * 0.31)) * 0.18;
    }

    // Overscan hides edge clamping during parallax displacement
    float overscan = max(0.84, 0.96 - strength * 1.8 - abs(dolly));
    vec2 baseUv = computeCoverUv(vUv, overscan);
    vec2 tilt = (uGaze + idleDrift) * vec2(1.0, -1.0);
    vec2 maxOffset = tilt * strength;

    int steps = uQuality < 0.5 ? 6 : (uQuality < 1.5 ? 10 : 16);

    // 1. Disocclusion-inpainted background layer shifts inversely for deep volume
    vec2 bgUv = clamp(baseUv + maxOffset * 0.38, 0.002, 0.998);
    vec3 bgCol = texture(uBgTex, bgUv).rgb;

    // 2. Depth-raymarched POM midground + foreground geometry
    vec2 pomUv = traceParallaxUv(baseUv, maxOffset, steps);
    float pomDepth = texture(uDepthTex, pomUv).r;
    float pomMask = texture(uMaskTex, pomUv).r;
    vec3 pomCol = texture(uImageTex, pomUv).rgb;

    // 3. Dedicated foreground layer shifted closer for crisp foreground/background separation
    vec2 fgUv = clamp(baseUv - maxOffset * 0.72, 0.002, 0.998);
    float fgMask = texture(uMaskTex, fgUv).r;
    vec3 fgCol = texture(uImageTex, fgUv).rgb;
    float fgDepth = texture(uDepthTex, fgUv).r;

    // Composite: inpainted background -> POM relief midground -> separated foreground
    float midWeight = smoothstep(0.08, 0.65, pomMask);
    vec3 color = mix(bgCol, pomCol, midWeight * 0.85);
    float fgBlend = smoothstep(0.18, 0.82, fgMask);
    color = mix(color, fgCol, fgBlend);

    float surfaceDepth = mix(texture(uDepthTex, bgUv).r, mix(pomDepth, fgDepth, fgBlend), max(midWeight * 0.5, fgBlend));

    // 4. Optional Cinematic Lighting derived from real depth surface normals
    if (uCinematicLight > 0.5) {
        vec2 texel = 1.0 / max(uImageSize, vec2(256.0));
        float eps = 2.2;
        vec2 nUv = mix(pomUv, fgUv, fgBlend);
        float dL = texture(uDepthTex, clamp(nUv - vec2(texel.x * eps, 0.0), 0.002, 0.998)).r;
        float dR = texture(uDepthTex, clamp(nUv + vec2(texel.x * eps, 0.0), 0.002, 0.998)).r;
        float dD = texture(uDepthTex, clamp(nUv - vec2(0.0, texel.y * eps), 0.002, 0.998)).r;
        float dU = texture(uDepthTex, clamp(nUv + vec2(0.0, texel.y * eps), 0.002, 0.998)).r;

        vec3 N = normalize(vec3((dL - dR) * 5.5, (dD - dU) * 5.5, 1.0));
        vec3 L = normalize(vec3(tilt.x * 1.4 + sin(uTime * 0.5) * 0.45, -tilt.y * 1.1 + 0.55, 0.95));
        vec3 V = vec3(0.0, 0.0, 1.0);
        vec3 H = normalize(L + V);

        float diff = max(dot(N, L), 0.0);
        float spec = safePow(max(dot(N, H), 0.0), 28.0);
        float rim = safePow(1.0 - max(dot(N, V), 0.0), 3.0);

        // Apply crisp rim highlight & key shading mostly to raised foreground planes
        float fgFactor = smoothstep(0.32, 0.85, surfaceDepth);
        color *= mix(0.84, 1.08, diff * 0.65 + 0.35);
        color += vec3(1.0, 0.24, 0.20) * rim * fgFactor * 0.24;
        color += vec3(1.0, 0.88, 0.85) * spec * fgFactor * 0.14;

        // Subtle atmospheric depth separation darkening distant plane slightly
        float farHaze = (1.0 - surfaceDepth) * 0.18;
        color = mix(color, color * 0.70 + vec3(0.04, 0.01, 0.02), farHaze);
    }

    // 5. Optional subtle eye glint & soft cinematic blink pulse
    if (uEyeAnim > 0.5) {
        vec2 glintPos = vec2(0.5 + tilt.x * 0.14, 0.42 - tilt.y * 0.10);
        float gDist = length((vUv - glintPos) * vec2(1.0, uResolution.y / max(uResolution.x, 1.0)));
        float glintPulse = 0.5 + 0.5 * sin(uTime * 2.2);
        color += vec3(1.0, 0.14, 0.16) * exp(-gDist * gDist * 46.0) * 0.12 * glintPulse * smoothstep(0.4, 0.9, surfaceDepth);

        // Gentle atmospheric edge blink closure
        float lidOpen = mix(1.25, 0.22, clamp(uBlink, 0.0, 1.0));
        float edgeMask = smoothstep(lidOpen, lidOpen * 0.62, abs(vUv.y - 0.5) * 2.0);
        color *= mix(0.25, 1.0, edgeMask);
    }

    // Light vignette preserving rich OLED contrast without clipping subject
    float vig = 1.0 - smoothstep(0.75, 1.55, length((vUv - 0.5) * vec2(1.15, 1.05)));
    color *= mix(0.82, 1.0, vig);

    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
